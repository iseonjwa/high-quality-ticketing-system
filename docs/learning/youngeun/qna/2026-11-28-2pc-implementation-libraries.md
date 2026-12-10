---
title: 2PC는 보통 직접 구현하나, 라이브러리를 쓰나
date: 2026-11-28
updated: 2026-11-28
asker: kye
level: 중급
tags: [2pc, xa, jta, distributed-transaction, spring]
---

# 2PC는 보통 직접 구현하나, 라이브러리를 쓰나

## 질문
2PC는 구현을 보통 직접 하나, 아니면 라이브러리나 패키지가 있나.

## 짧은 답
- 직접 구현하는 경우는 거의 없다. 조정자 로그, 재전송, 장애 복구, in-doubt 정리까지 맞추기 어렵기 때문이다.
- 표준이 있다. X/Open XA가 "조정자(트랜잭션 관리자)와 참여자(자원 관리자) 사이의 prepare·commit·rollback 약속"을 정해 두었고, DB·메시지 큐 드라이버가 이를 구현한다.
- 자바에서는 JTA(Jakarta Transactions) API로 쓰고, 조정자 구현체는 Narayana, Atomikos 같은 트랜잭션 관리자 라이브러리나 애플리케이션 서버(WildFly, WebLogic 등)가 맡는다. 개발자는 `@Transactional`을 쓰고 XA를 지원하는 데이터 소스를 연결하면 된다.
- 또 하나의 흔한 경우는 "2PC를 쓰고 있지만 직접 안 보이는" 경우다. 분산 DB나 Kafka 트랜잭션이 내부에서 2PC와 비슷한 프로토콜을 돌린다.

## 자세히

### 1. 역할 나누기 (XA 모델)
| 역할 | 누가 | 예 |
|---|---|---|
| 애플리케이션 | 트랜잭션 시작·종료만 요청 | `@Transactional` 메서드 |
| 트랜잭션 관리자(조정자) | prepare·commit 지휘, 결정 로그, 복구 | Narayana, Atomikos, 애플리케이션 서버 내장 |
| 자원 관리자(참여자) | XA 인터페이스로 prepare·commit 수행 | PostgreSQL(`PGXADataSource`), MySQL InnoDB XA, IBM MQ, ActiveMQ 등 |

### 2. 스프링에서 쓰는 모습(개념)
```java
// XA 데이터 소스 두 개를 JTA 트랜잭션 관리자에 등록해 두면
@Transactional   // JtaTransactionManager
public void transfer() {
    reservationRepository.confirm(...);   // DB 1
    paymentRepository.save(...);          // DB 2
}   // 메서드가 끝날 때 트랜잭션 관리자가 두 DB에 prepare → commit
```
코드에는 2PC가 보이지 않는다. 대신 설정과 운영이 무겁다.
- 각 자원이 XA를 지원해야 한다. PostgreSQL은 `max_prepared_transactions`를 0보다 크게 켜야 한다.
- 트랜잭션 관리자의 로그 파일을 안정적인 디스크에 두고, 재시작 때 복구가 돌게 해야 한다.
- in-doubt로 남은 prepared 트랜잭션(PostgreSQL `pg_prepared_xacts`)을 감시하고 정리해야 한다.
- 스프링 부트의 JTA 지원 범위는 버전마다 바뀌었다. 예전에는 Atomikos·Bitronix 스타터를 직접 제공했지만 지금은 외부 스타터를 쓰는 쪽으로 바뀐 것으로 안다. 쓰기 전에 사용하는 버전의 문서를 확인한다(이 노트 작성 때 웹 검색으로 확인하지 못함).

### 3. 안 보이게 쓰이는 2PC
- 분산 DB: 여러 노드에 걸친 트랜잭션을 DB가 내부에서 2PC류로 처리한다(예: Google Spanner, CockroachDB, PostgreSQL 확장 Citus).
- Kafka 트랜잭션: 프로듀서가 여러 파티션에 쓰고 소비 오프셋까지 한 번에 commit할 때, 브로커의 트랜잭션 코디네이터가 2PC와 비슷한 방식으로 commit 표시를 남긴다. 다만 Kafka 안에서만 원자적이고, Kafka는 XA에 참여하지 않으므로 외부 DB와 묶이지는 않는다.

### 4. 직접 구현하지 않는 이유
- 조정자 결정 로그를 안정 저장소에 쓰고, ACK가 올 때까지 재전송하고, 재시작 때 in-doubt를 복구하는 코드는 장애 조합이 많아 검증이 어렵다.
- 참여자 쪽(prepare 상태를 디스크에 유지하고 잠금을 되살리기)은 DB 엔진이 해 줘야 하는 일이라 애플리케이션이 대신할 수 없다.
- MSA에서는 외부 API·메시지 브로커처럼 XA에 참여하지 않는 자원이 많아 2PC 자체를 피하고 SAGA를 쓰는 경우가 많다.

## 이 프로젝트에서는
- JTA·XA 의존성이나 설정이 없다(2026-11-28 저장소 검색 기준). 예매·결제는 SAGA, DB와 Kafka 사이는 Outbox로 맞춘다.

## 면접 포인트
- "2PC를 어떻게 적용하나?" → 직접 구현하지 않고 XA 표준을 따른다. 자바는 JTA와 Narayana·Atomikos 같은 트랜잭션 관리자, XA 데이터 소스로 쓴다. 대신 각 자원의 XA 지원, 조정자 로그·복구, in-doubt 감시가 필요하다.
- "Kafka와 DB를 2PC로 묶을 수 있나?" → Kafka는 XA에 참여하지 않는다. 그래서 Outbox 패턴으로 DB 트랜잭션 안에 이벤트를 저장하고 나중에 발행한다.

## 참고
- X/Open DTP: The XA Specification
- Jakarta Transactions(JTA) 명세
- PostgreSQL 문서: `PREPARE TRANSACTION`, `max_prepared_transactions`, `pg_prepared_xacts`
- [2PC commit 단계 실패 노트](2026-11-26-2pc-commit-phase-failure.md)
