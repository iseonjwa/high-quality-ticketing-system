---
title: 왜 도메인은 인프라스트럭처 계층에 의존하면 안 되나
date: 2026-11-25
updated: 2026-11-25
asker: kye
level: 중급
tags: [layered-architecture, dependency-rule, dip, port-adapter, domain]
---

# 왜 도메인은 인프라스트럭처 계층에 의존하면 안 되나

## 질문
왜 도메인이 인프라스트럭처 계층에 의존하면 안 되나. 인프라 계층은 바뀌기 쉽고, 도메인 코드를 잘못 바꿀 위험이 있어서인가.

## 짧은 답
- 절반은 맞다. "인프라는 바뀌기 쉽다"가 핵심 이유다. 다만 "잘못 바꿀 위험"보다는 "바꿀 필요가 없는데 바꿔야 하게 된다"가 정확하다.
- 의존한다는 것은 "상대가 바뀌면 나도 바뀔 수 있다"는 뜻이다. 그래서 의존은 잘 안 바뀌는 쪽을 향해야 한다. 비즈니스 규칙(도메인)은 가장 안 바뀌고, 기술(Redis, JPA, Kafka)은 가장 자주 바뀐다.
- 도메인이 인프라에 의존하면 ① 기술을 바꿀 때 규칙 코드까지 고쳐야 하고 ② 규칙을 테스트하려면 Redis·DB가 있어야 하고 ③ 규칙과 기술 세부가 한 코드에 섞인다.
- 해법은 의존 역전(DIP)이다. 도메인이 "나는 이런 기능이 필요하다"는 인터페이스를 자기 쪽에 정의하고, 인프라가 그것을 구현한다. 화살표가 인프라 → 도메인으로 바뀐다.

## 자세히

### 1. 의존 방향 = 변경이 전파되는 방향
`A → B`(A가 B를 import)이면, B의 메서드·예외·타입이 바뀔 때 A도 바뀐다. 반대로 A가 바뀌어도 B는 모른다.

| 계층 | 바뀌는 이유 | 얼마나 자주 |
|---|---|---|
| 도메인 | 비즈니스 규칙이 바뀔 때(1인 매수, 입장 판정) | 드물다 |
| 인프라 | 저장소·라이브러리·성능 개선(Redis 키 구조, Lua, 타임아웃, 차단기, DB 교체) | 자주 |

자주 바뀌는 것에 드물게 바뀌는 것이 매달리면, 드물게 바뀌어야 할 코드가 자주 바뀐다.

### 2. 의존하면 생기는 일 (가상의 나쁜 예)
```java
// 도메인 안에서 Redis를 직접 쓴다면
public class AdmissionRule {
    public boolean canEnter(StringRedisTemplate redis, long scheduleId, long seq) {
        String admitted = redis.opsForValue().get("queue:" + scheduleId + ":admitted");
        return seq <= Long.parseLong(admitted);
    }
}
```
- Redis 키 이름이나 클라이언트가 바뀌면 입장 규칙 클래스를 고쳐야 한다. 규칙은 그대로인데도.
- `seq <= admitted` 한 줄을 테스트하려고 Redis를 띄우거나 목을 만들어야 한다.
- Redis 타임아웃 예외(`QueryTimeoutException`)가 도메인을 지나 위로 올라간다.

### 3. 의존 역전으로 푸는 방법
```
[역전 전]  domain ──▶ infrastructure(Redis)
[역전 후]  domain (QueueRepository 인터페이스) ◀── infrastructure (RedisQueueRepository implements)
```
- 인터페이스는 도메인이 원하는 말(`enter`, `position`, `issueToken`)로 쓰고 Redis 용어를 담지 않는다.
- Redis를 다른 저장소로 바꾸면 구현체만 새로 만든다. 도메인·애플리케이션은 그대로다.
- 테스트는 가짜 구현체로 한다.

### 4. "잘못 바꿀 위험"은?
틀린 말은 아니지만 부수 효과다. 핵심은 사람의 실수가 아니라 구조상 강제되는 변경이다. 의존 방향이 맞으면 인프라를 고치는 사람이 도메인 파일을 열 이유 자체가 없다. 그래서 결과적으로 잘못 건드릴 일도 줄어든다.

### 5. 도메인은 언제 인프라를 "쓰고 싶어지나" (추가 질문)
질문: 도메인이 인프라에 의존하면 어떤 모습인가. 도메인이 언제 인프라를 쓰나.

답: 잘 짠 구조에서 도메인은 인프라를 직접 부르지 않는다. 판단에 필요한 값은 애플리케이션 계층이 인프라에서 꺼내 인자로 넘기고, 판단 결과를 저장하는 것도 애플리케이션이 한다. 도메인이 인프라를 쓰고 싶어지는 순간은 판단에 필요한 값이 손에 없을 때다.

| 필요한 것 | 의존한 모습(나쁜 예) | 지금 코드(좋은 예) |
|---|---|---|
| 현재 시각 | `Reservation.isPayable()` 안에서 `Instant.now()`나 DB `now()` 조회 | `isPayableAt(Instant now)`. 애플리케이션(`ReservationService`)이 `clock.instant()`로 꺼내 넘긴다 |
| 다른 데이터 | `ScheduleSeat`가 `SeatRepository`로 옆 좌석을 직접 조회 | 애플리케이션이 조회해 엔티티·정책 클래스에 넘긴다 |
| 저장 | `reservation.save()` 안에서 `EntityManager.persist` | 애플리케이션이 `repository.save(reservation)` |
| 외부 시스템 | `Reservation.pay()` 안에서 PG HTTP 클라이언트 호출 | 결제 서비스·Kafka 이벤트로 분리 |
| 저장소 상태로 판단 | `AdmissionRule`이 `StringRedisTemplate`으로 `admitted`를 읽어 비교 | 애플리케이션이 `QueueRepository`로 `seq`·`admitted`를 받아 `AdmissionRule.position(seq, admitted)`에 넘긴다 |

흐름은 항상 "애플리케이션이 꺼낸다 → 도메인이 판단한다 → 애플리케이션이 저장한다"다.

```java
// ReservationService (application)
if (!reservation.isPayableAt(clock.instant())) { ... }   // 시각은 애플리케이션이 꺼내 넘김
```

시각을 인자로 받기 때문에 테스트에서 "만료 9초 전", "11초 전"을 시계 조작 없이 넣어 볼 수 있다. 도메인 안에서 `Instant.now()`를 불렀다면 테스트가 실행 시각에 따라 흔들린다.

## 이 프로젝트에서는
- 인터페이스: `reservation-service/.../queue/domain/QueueRepository.java`. Redis import가 없다.
- 구현: `reservation-service/.../queue/infrastructure/RedisQueueRepository.java`가 `StringRedisTemplate`·Lua로 구현한다.
- 예외 번역: Redis 타임아웃(`QueryTimeoutException`, `RedisConnectionFailureException`)과 차단기 열림(`CallNotPermittedException`)을 인프라 구현체가 잡아 도메인 예외 `QueueStorageUnavailableException`으로 바꿔 던진다. 위쪽(`QueueExceptionHandler`)은 Redis 예외를 모른 채 503 + Retry-After로 답한다(11/11 대기열 Redis 시한 초과를 503으로 바꾼 결정).
- 의존 규칙의 정본은 SA 13장과 ADR 0043이다. 계층 축 역방향 의존이 0건이라는 측정은 `docs/learning/kangmin/qna/2026-11-12-package-layers-and-dependency-exceptions.md`에 있다.
- 실용적 예외: 도메인 엔티티는 JPA 애너테이션(`@Entity`, `@Column`)을 쓴다. 엄밀히는 인프라 기술이지만, 매핑 클래스를 따로 두는 비용이 커서 받아들였다.

## 면접 포인트
- "도메인이 인프라에 의존하면 왜 안 되나?" → 의존은 변경이 전파되는 방향이다. 가장 안정적인 비즈니스 규칙이 가장 자주 바뀌는 기술에 끌려다니지 않게, 도메인이 인터페이스를 갖고 인프라가 구현하게 뒤집는다.
- "그럼 엔티티에 JPA 애너테이션은?" → 엄밀히 위반이다. 이 프로젝트는 매핑 분리 비용 대비 이득이 작아 허용했다. 대신 Redis·Kafka 같은 나머지 기술은 도메인에 들이지 않았다.

## 참고
- `docs/core/SA MASTER.md` 13장, `docs/decisions/0043-inbound-adapters-in-presentation.md`
- [도메인이 갖고 있는 비즈니스 규칙](2026-11-25-domain-business-rules.md)
