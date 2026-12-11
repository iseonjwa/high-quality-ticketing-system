---
title: 4계층은 3계층에 인프라 계층을 더한 것인가, 원래 4계층에서 기술 부분을 인프라로 넘긴 것인가
date: 2026-11-25
updated: 2026-11-25
asker: kye
level: 중급
tags: [layered-architecture, ddd, dip, hexagonal, history]
---

# 4계층은 3계층에 인프라 계층을 더한 것인가, 원래 4계층에서 기술 부분을 인프라로 넘긴 것인가

## 질문
4계층 구조는 3계층이었는데 도메인에서 실제 기술로 구현되는 부분을 분리하려고 인프라 계층을 둔 것인가, 아니면 원래 4계층이었는데 도메인에서 기술로 구현하던 부분을 인프라 계층에 넘긴 것인가.

## 짧은 답
- 3계층에서 출발한 쪽이 맞다. 다만 인프라 계층을 "새로 더한" 것은 아니다. 3계층에도 기술을 맡는 아래층(데이터 접근 계층)이 이미 있었다.
- 3계층 → 4계층에서 바뀐 것은 두 가지다. ① 가운데 비즈니스 계층을 응용(흐름·트랜잭션)과 도메인(규칙)으로 쪼갰다. ② 데이터 접근 계층을 DB뿐 아니라 메시징·외부 API 같은 기술 전체를 맡는 인프라 계층으로 넓혔다. 이 4계층 이름은 에릭 에반스의 『도메인 주도 설계』(2003)가 널리 퍼뜨렸다.
- "도메인이 인프라를 모른다"(의존 역전)는 그다음 단계다. 에반스의 원래 그림도 위에서 아래로 의존하고 인프라가 맨 아래였다. 화살표를 인프라 → 도메인으로 뒤집는 것을 원칙으로 못 박은 것은 헥사고날(2005)·어니언(2008)·클린 아키텍처(2012) 쪽이다.
- 이 프로젝트의 4계층은 에반스의 4계층 이름에 의존 역전을 더한 형태다.

## 자세히

### 1. 단계별 변화
| 단계 | 계층 | 의존 방향 | 바뀐 점 |
|---|---|---|---|
| 3계층 | 표현 / 비즈니스 로직 / 데이터 접근 | 위 → 아래. 비즈니스가 DAO를 직접 부른다 | 출발점 |
| DDD 4계층(에반스) | 표현 / 응용 / 도메인 / 인프라 | 위 → 아래가 기본. 인프라는 모든 계층을 받쳐 준다 | 비즈니스를 응용·도메인으로 분리, 데이터 접근을 인프라로 넓힘 |
| 의존 역전형(헥사고날·어니언·클린) | 안쪽 도메인, 바깥쪽 어댑터 | 바깥 → 안. 인프라가 도메인 인터페이스를 구현한다 | 도메인이 아무것도 모르게 됨 |

### 2. 왜 가운데를 쪼갰나
3계층의 비즈니스 계층에는 "규칙"과 "일 처리 순서"가 섞인다. 예를 들어 선점 서비스 하나에 "1인 4매"(규칙)와 "트랜잭션 열기 → 좌석 잠금 → 예매 저장 → 결제 토큰 발급"(순서)이 같이 있다. 규칙은 잘 안 바뀌고 순서는 기능이 늘 때마다 바뀌므로 둘을 나눴다. 순서는 응용(`SyncSeatHoldService`), 규칙은 도메인(`Reservation.isPayableAt`, `ScheduleSeat.isHoldable`)이다.

### 3. 왜 데이터 접근을 인프라로 넓혔나
요즘 서비스가 바깥과 주고받는 것은 DB만이 아니다. 이 프로젝트만 봐도 PostgreSQL, Redis(대기열), Kafka(결제 결과, 접수형 선점), PG HTTP 호출, 캐시가 있다. 이것들을 "기술 세부"라는 한 계층으로 묶은 것이 인프라 계층이다.

### 4. 왜 화살표를 뒤집었나
3계층과 에반스의 원래 그림은 위 → 아래라서, 도메인이 아래의 인프라를 import할 수 있었다. 그러면 기술이 바뀔 때 규칙 코드가 따라 바뀌고, 규칙을 테스트하려면 DB가 필요하다. 그래서 도메인이 필요한 기능을 인터페이스(저장소)로 정의하고 인프라가 구현하게 뒤집었다. 에반스도 저장소 인터페이스는 도메인에 두는 방식을 썼지만, 계층 전체의 원칙으로 정리된 것은 이후 아키텍처들이다.

### 5. 에반스의 원래 그림에서 도메인은 인프라에 의존했나 (추가 질문)
의존해도 되는 구조였다. 에반스의 계층형 아키텍처는 "각 계층은 자기 아래 계층에만 의존한다"이고 인프라가 맨 아래라서, 도메인 → 인프라 화살표가 허용된다. 에반스는 인프라를 "위 계층들을 받쳐 주는 일반 기술 기능(도메인의 영속화, 응용의 메시지 전송 등)"으로 설명하고, 도메인 상태를 저장하는 기술 세부는 인프라에 "맡긴다"고 썼다. 맡기는 쪽(도메인)이 맡는 쪽(인프라)을 아는 방향이다.

다만 "의존해야 한다"는 아니었다. 같은 책의 저장소 패턴은 저장소 인터페이스를 도메인 언어로 정의하고 구현에 인프라 기술을 쓰는 방식이라, 저장소에 한해서는 이미 의존 역전과 같은 모양이다. 도메인 → 인프라 화살표를 아예 금지한 것이 이후 아키텍처들의 차이다.

도메인이 인프라에 의존하는 모양(허용되던 방식, 이 프로젝트 코드로 가정)
```java
// reservation/domain/entity/Reservation.java
import com.iseonjwa.reservation.reservation.infrastructure.messaging.KafkaReservationPublisher;

public class Reservation {
    public void confirm(KafkaReservationPublisher publisher) {
        if (status != HELD) throw new IllegalStateException();
        this.status = CONFIRMED;
        publisher.send("reservation-confirmed", this.id);   // 도메인이 Kafka 구현을 직접 앎
    }
}
```
```java
// 흔한 스프링 예: 도메인 저장소가 Spring Data를 상속
public interface ScheduleRepository extends JpaRepository<Schedule, Long> { }
// 도메인 패키지가 org.springframework.data.jpa(JPA 기술)를 import한다
```

의존을 막은 모양(이 프로젝트 실제)
```java
// concert/domain/repository/ScheduleRepository.java : 스프링·JPA import 없음
public interface ScheduleRepository {
    Optional<Schedule> findById(Long id);
    Optional<Schedule> findByIdForUpdate(Long id);
}
// 구현은 concert/infrastructure/persistence 에 있다
```
이벤트 발행도 도메인이 Kafka를 부르지 않고, 응용 계층이 Outbox에 저장 요청을 하면 인프라의 Outbox 릴레이가 보낸다(SA 13장).

### 6. 그 예시에서 인프라는 무슨 일을 하나 (추가 질문)
5절 예시에서도 Kafka 일은 인프라가 한다. 도메인은 "확정되면 알린다"(언제·무엇을)만 정하고, 어떻게 보내는지는 인프라 클래스 안에 있다.

```java
// infrastructure/messaging/KafkaReservationPublisher.java  — 인프라가 하는 일
public class KafkaReservationPublisher {
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;

    public void send(String type, Long reservationId) {
        String payload = json.writeValueAsString(new Envelope(type, reservationId, Instant.now()));  // 직렬화
        kafka.send("reservation-events", reservationId.toString(), payload)                          // 토픽·키
             .get(1, SECONDS);                                                                       // 브로커 확인·시한
        // 실패 처리, 재시도, 지표 ...
    }
}
```

세 경우를 나누면 차이가 보인다.

| 경우 | Kafka 일은 누가 | 도메인이 아는 것 | 문제 |
|---|---|---|---|
| ① 계층 없음 | 도메인 엔티티 안에서 `KafkaTemplate`·직렬화까지 직접 | Kafka 전부 | 규칙과 기술이 한 메서드에 섞임 |
| ② 에반스 허용형(5절 예시) | 인프라 `KafkaReservationPublisher` | 그 구체 클래스 이름·메서드·위치 | 일은 나눴지만 도메인 코드가 인프라 클래스를 import. 그 클래스를 바꾸거나 다른 기술로 갈아 끼우면 도메인도 고친다. 테스트에 그 클래스가 필요하다 |
| ③ 의존 역전형(이 프로젝트) | 인프라 구현체 | 도메인이 정한 인터페이스(또는 아무것도 모름) | 기술 교체·테스트가 도메인과 무관 |

②는 "일을 떠넘긴" 단계이고, ③은 "누구에게 떠넘기는지도 모르게 한" 단계다. 의존 규칙이 문제 삼는 것은 일을 누가 하느냐가 아니라 import(아는 것)의 방향이다.

## 이 프로젝트에서는
- SA 13장(결정 기록 #22, 10/26): 표현·응용·도메인·인프라 4계층, 도메인은 아무것도 의존하지 않음(JPA 애너테이션만 예외), 인프라는 도메인 인터페이스를 구현.
- ADR 0043(11/3): Kafka 소비자·스케줄러 같은 "들어오는 입구"는 인프라가 아니라 표현 계층에 둔다. 헥사고날의 "들어오는 어댑터 / 나가는 어댑터" 구분을 따른 것이다. 인프라에는 나가는 구현(JPA, Redis, Kafka 발행, PG 클라이언트)만 남는다.
- 대기열 예: `queue/domain/QueueRepository`(인터페이스) ← `queue/infrastructure/RedisQueueRepository`(구현).

## 면접 포인트
- "3계층과 4계층의 차이는?" → 비즈니스 계층을 응용(유스케이스·트랜잭션)과 도메인(규칙)으로 나누고, 데이터 접근을 인프라(DB·메시징·외부 API)로 넓혔다. 이 프로젝트는 여기에 의존 역전을 더해 도메인이 인프라를 모르게 했다.
- "그냥 계층형과 헥사고날은 뭐가 다른가?" → 계층형은 위 → 아래 의존이 기본이고, 헥사고날은 도메인을 중심에 두고 모든 기술을 바깥 어댑터로 본다. 이 프로젝트는 계층형 패키지에 헥사고날의 의존 방향과 입구·출구 구분(ADR 0043)을 섞었다.

## 참고
- Eric Evans, 『Domain-Driven Design』(2003), Layered Architecture
- Martin Fowler, 『Patterns of Enterprise Application Architecture』(2002), Layering
- Alistair Cockburn, Hexagonal Architecture(2005) / Jeffrey Palermo, Onion Architecture(2008) / Robert C. Martin, The Clean Architecture(2012)
- `docs/core/SA MASTER.md` 13장, `docs/decisions/0043-inbound-adapters-in-presentation.md`
- [4계층 상세(강민)](../../kangmin/qna/2026-10-27-four-layer-architecture.md)
