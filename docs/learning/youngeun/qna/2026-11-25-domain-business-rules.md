---
title: 도메인이 갖고 있는 비즈니스 규칙이란 무엇인가
date: 2026-11-25
updated: 2026-11-25
asker: kye
level: 기초
tags: [domain, business-rule, layered-architecture, ddd]
---

# 도메인이 갖고 있는 비즈니스 규칙이란 무엇인가

## 질문
도메인이 갖고 있는 비즈니스 규칙이라는 게 정확히 무엇인가. 간단한 예시를 들어 달라.

## 짧은 답
- 비즈니스 규칙은 "이 서비스가 하는 일 자체가 정한 규칙"이다. 기술(DB, Redis, HTTP, Kafka)을 바꿔도 그대로 남는다.
- 판별법: 기획자나 운영자에게 말해도 알아듣는 문장이면 비즈니스 규칙이다. "좌석은 1인 4매까지", "오픈 시각 전에는 못 산다".
- "도메인이 갖는다"는 그 규칙을 서비스·컨트롤러에 흩뿌리지 않고, 규칙의 주인인 객체(엔티티·정책 클래스)의 메서드 안에 둔다는 뜻이다.

## 자세히

### 1. 비즈니스 규칙과 아닌 것
| 비즈니스 규칙 (도메인) | 기술·흐름 (도메인 밖) |
|---|---|
| 추첨석은 일반 선점으로 못 잡는다 | 좌석 행을 `SELECT ... FOR UPDATE`로 잠근다 |
| 결제는 선점 만료 10초 전까지만 된다 | 결제 결과를 Kafka 이벤트로 받는다 |
| 오픈 시각 정각부터 판매, 공연 시작 정각에 마감 | 요청 본문을 JSON으로 파싱한다 |
| 내 앞 대기 인원 = 내 번호표 - 입장 커서 | 대기열 상태를 Redis ZSET에 둔다 |

왼쪽은 DB를 MongoDB로 바꾸든 API를 gRPC로 바꾸든 그대로다. 오른쪽은 기술을 바꾸면 바뀐다.

### 2. 규칙을 도메인에 두는 것과 아닌 것
서비스에 흩어진 경우

```java
// 서비스 A
if (seat.getStatus() == AVAILABLE && seat.getGrade() != LOTTERY) { ... }
// 서비스 B (좌석 조회) — 같은 조건을 또 씀. 한쪽만 고치면 어긋난다
```

도메인이 가진 경우

```java
// ScheduleSeat
public boolean isHoldable() {
    return status == ScheduleSeatStatus.AVAILABLE && grade != SeatGrade.LOTTERY;
}
// 서비스는 seat.isHoldable()만 부른다
```

얻는 것: 규칙이 한 곳에 있어 찾기 쉽고, 바꿀 때 한 곳만 고치며, DB·스프링 없이 단위 테스트할 수 있다.

### 3. 도메인이 비즈니스 규칙만 다루면 좋은 점 (추가 질문)
| 좋은 점 | 왜 | 이 프로젝트 예 |
|---|---|---|
| 테스트가 빠르고 결과가 일정하다 | DB·Redis·스프링 없이 값만 넣고 결과를 본다. 시각도 인자로 받아 실행 시각에 흔들리지 않는다 | `AdmissionRuleTest`는 `position(15334, 100) == 15234` 한 줄이다. `DrawRankerTest`·`SeatAllocatorTest`도 스프링 없이 돈다 |
| 규칙을 한 곳에서 바꾼다 | 같은 판단을 여러 곳이 같은 메서드로 부른다 | `Reservation.isPayableAt`을 `ReservationService`, `SyncSeatHoldService`, `SeatHoldRequestQueryService` 세 곳이 쓴다. "10초"를 바꾸면 한 곳만 고친다 |
| 읽으면 규칙이 보인다 | 기술 코드가 섞이지 않아 메서드가 곧 규칙 문장이다 | `isHoldable()` = "AVAILABLE이고 추첨석이 아님" |
| 기술을 바꿔도 규칙이 안 흔들린다 | 의존 방향이 인프라 → 도메인이다 | 대기열 Redis 타임아웃·차단기를 여러 번 바꿨지만 `AdmissionRule`은 그대로다 |
| 기획과 말이 맞는다 | 코드 이름이 기획 용어와 같아 리뷰·회의에서 바로 대조한다 | "선점 만료 10초 전까지 결제" ↔ `PAYMENT_CLOSE_MARGIN` |

대가: 판단에 필요한 값을 애플리케이션이 꺼내 넘겨야 해서 호출 코드가 조금 늘고, 동시성 때문에 쿼리·Lua에도 같은 조건을 둬야 하는 곳은 두 군데를 함께 고쳐야 한다(`isHoldable()` 주석).

## 이 프로젝트에서는
- `ScheduleSeat.isHoldable()`: 일반 선점이 잡을 수 있는 좌석 = `AVAILABLE`이고 추첨석이 아님(ADR 0037). 코드 주석대로 같은 조건이 선점·조회 쿼리에도 있어 완전히 한 곳은 아니다.
- `Reservation.isPayableAt(now)`: `HELD`이고 `now < holdExpiresAt - 10초`일 때만 결제 가능. 만료 스케줄러가 늦어도 시각으로 판단한다.
- `Schedule.saleStatusAt(now)`: 오픈 정각부터 판매 중, 공연 시작 정각부터 마감.
- `Schedule.create(...)`: 오픈 시각은 공연 시작보다 앞서야 하고, 1인 매수 기본값은 4, 선점 시간 기본값은 5분.
- `AdmissionRule.position(seq, admitted)`: 내 앞 대기 인원 = `max(0, seq - admitted)`.
- 대기열의 `seq <= admitted` 입장 판정은 Redis 원자성 때문에 Lua 안에 있다(11/15 결정). 비즈니스 규칙이 기술 쪽 코드에 들어간 예이고, 원자성과 맞바꾼 선택이다.

## 면접 포인트
- "비즈니스 규칙을 왜 도메인에 두나?" → 기술이 바뀌어도 남는 핵심이라 기술 코드와 섞이면 찾고 바꾸기 어렵다. 한 곳에 두면 중복 판단이 어긋나지 않고, 프레임워크 없이 테스트할 수 있다.
- "항상 도메인에 둘 수 있나?" → 아니다. 동시성 때문에 DB 조건문이나 Redis Lua 안에 둬야 하는 규칙도 있다. 그럴 때는 위치를 주석·문서로 남기고 같은 규칙을 테스트로 묶는다.

## 참고
- `reservation-service/src/main/java/com/iseonjwa/reservation/concert/domain/entity/ScheduleSeat.java`, `Schedule.java`
- `reservation-service/src/main/java/com/iseonjwa/reservation/reservation/domain/entity/Reservation.java`
- `reservation-service/src/main/java/com/iseonjwa/reservation/queue/domain/AdmissionRule.java`
- `docs/learning/kangmin/qna/2026-10-27-four-layer-architecture.md`
