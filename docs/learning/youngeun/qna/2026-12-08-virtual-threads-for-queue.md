---
title: 대기열에 가상 스레드를 써 볼 만한가
date: 2026-12-08
updated: 2026-12-08
asker: kye
level: 응용
tags: [virtual-thread, queue, tomcat-threads, littles-law, redis, lettuce, java21, pinning, backpressure]
---

# 대기열에 가상 스레드를 써 볼 만한가

## 질문
대기열에서도 가상 스레드를 써 볼 만할까.

## 짧은 답
지금은 켤 이유가 약하다. 가상 스레드는 "스레드가 오래 기다려서 스레드가 모자랄 때" 효과가 있다. 대기열 요청은 Redis를 몇 ms 부르고 끝나서 스레드가 거의 기다리지 않는다. 지금까지 대기열의 첫 병목도 Tomcat 스레드가 아니라 Gateway였다. 켜기 전에 "대기열 부하에서 바쁜 스레드가 200에 붙는가"를 먼저 재는 것이 순서다.

## 자세히

### 가상 스레드가 효과 있는 경우
식당에 비유하면 플랫폼 스레드는 정직원 200명이다. 손님 주문을 받고 음식이 나올 때까지 그 자리에 서서 기다린다. 음식이 오래 걸리면 직원이 모자라 새 손님을 못 받는다. 가상 스레드는 기다리는 동안 자리를 비우고 다른 손님을 받는 방식이라, 기다림이 긴 일(느린 외부 API, LLM 호출)에서 이득이 크다. `assistant-service`(LLM 대기)와 `mock-pg`(장애 주입으로 최대 60초 지연)가 가상 스레드를 켠 이유가 이것이다.

### 대기열은 기다림이 짧다
대기열 진입·순번 조회·토큰 발급은 Redis Lua 스크립트 한 번이라 보통 수 ms다(Redis 명령 시한도 200ms). 동시에 바쁜 스레드 수는 대략 "초당 요청 × 한 건 시간"이다(리틀의 법칙).

```
초당 2,000건 × 0.002초 = 동시에 바쁜 스레드 약 4개   (Tomcat 기본 200개)
```

스레드가 남아도는 상황에서 가상 스레드로 바꿔도 빨라질 것이 없다. 직원이 남는 식당에 아르바이트 방식을 들여도 음식은 빨리 안 나온다.

### 지금까지의 측정
- 대기열 진입 부하(Q1) 2,000~3,000/s에서 실패한 지점은 Gateway의 `auth-redis` 차단기였다. 요청이 reservation에 닿기 전이라 Tomcat 스레드는 병목이 아니었다(`docs/learning/kangmin/qna/2026-11-10-gateway-threads-bulkhead-vs-server-spec.md`).
- 같은 서비스의 좌석 선점에서는 가상 스레드를 실제로 비교해 봤다(`docs/design/reservation/seathold-perf-loop.md` 1-4·1-5, 조건 D). 스레드 고갈은 없어졌지만 동시성 상한(C)보다 나은 점이 없어 채택하지 않았다.

### 켰을 때 생기는 일
- **서비스 전체가 바뀐다.** `spring.threads.virtual.enabled`는 서비스 단위 설정이다. 대기열은 reservation-service 안에 좌석 선점(JPA, 커넥션 풀 5개)과 같이 있어서, 대기열만 켜는 것이 아니라 선점까지 바뀐다.
- **거절 지점이 사라진다.** 스레드 200개는 "이 이상은 못 받는다"는 자연스러운 둑 역할도 한다. 가상 스레드는 사실상 무제한이라 몰린 요청을 다 받아 Redis·DB로 그대로 넘긴다. 과부하를 막으려면 세마포어 같은 상한을 따로 둬야 한다(`assistant-service`가 그렇게 한다).
- **Java 21 고정 문제.** Java 21에서는 `synchronized` 안에서 기다리면 가상 스레드가 OS 스레드에 고정된다(JDK 24에서 해결). 그래서 SA 9-1에서 기본으로 끄고, 켤 때는 고정 지점을 먼저 확인하기로 했다.

### 써 볼 만해지는 조건
대기열 부하에서 reservation의 `tomcat_threads_busy_threads`가 200 근처에 붙고, 그때 Redis와 CPU는 여유가 있을 때다. 이 지표는 `reservation-service/k6/compose.b8-observe.yml`의 `server.tomcat.mbeanregistry.enabled`로 켜서 볼 수 있다. 그 결과가 나오기 전에는 켜지 않는 쪽이 맞다. 학습 목적으로 로컬에서 켜고 끄며 비교해 보는 실험은 해 볼 만하다.

## 이 프로젝트에서는
- 가상 스레드 사용: `assistant-service`, `mock-pg`만 켬.
- 대기열 위치: `reservation-service/.../queue`, Redis 호출은 `RedisQueueRepository`(StringRedisTemplate + Lua).
- 관련 결정: SA 9-1(Java 21, 가상 스레드 기본 끔), `docs/design/reservation/seathold-perf-loop.md`(선점에서 가상 스레드 미채택).

## 면접 포인트
- 가상 스레드는 처리 속도를 올리는 기술이 아니라 "기다리는 동안 스레드를 놓아 동시에 더 많이 기다리게 하는" 기술이다. 한 건이 짧으면 이득이 없다.
- 스레드 수 제한이 사라지면 과부하 방어선도 같이 사라지므로 별도 상한이 필요하다.

## 참고
- JEP 444(가상 스레드), JEP 491(synchronized 고정 해결, JDK 24)
