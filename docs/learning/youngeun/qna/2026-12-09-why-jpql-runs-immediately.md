---
title: JPQL은 왜 쓰기 지연 저장소에 쌓이지 않고 바로 DB로 가나
date: 2026-12-09
updated: 2026-12-09
asker: kye
level: 기초
tags: [jpa, hibernate, jpql, flush, flush-mode-auto, write-behind, bulk-update]
---

# JPQL은 왜 쓰기 지연 저장소에 쌓이지 않고 바로 DB로 가나

## 질문
JPQL은 JPA가 SQL로 만든 뒤 쓰기 지연 저장소에 넣는 게 아니라 바로 DB로 보내나. 왜 그런가.

## 짧은 답
바로 보낸다. 쓰기 지연 저장소에 쌓이는 것은 "엔티티를 이렇게 바꿨다"는 변경(persist, 필드 수정, remove)뿐이다. JPQL은 "지금 결과를 달라"는 요청이라 나중에 보낼 수 없다. 조회 결과(목록)나 수정한 행 수를 그 자리에서 돌려줘야 하기 때문이다.

## 자세히

### 실험 결과 (Hibernate 7.4.13, H2)
```java
em.persist(new Member(2L, "N"));            // SQL 없음 (쓰기 지연)
em.createQuery("select o from Other o")...  // select other  (바로 나감)
em.createQuery("select x from Member x")... // insert member → select member
```

두 번째 JPQL 앞에 쌓여 있던 INSERT가 먼저 나갔다. 이것이 자동 flush(`FlushMode.AUTO`)다.

### 왜 바로 가야 하나
식당 주문표에 비유하면 쓰기 지연 저장소는 "모아 뒀다가 한꺼번에 주방에 넘기는 주문표"다. 반면 JPQL 조회는 "지금 남은 재료가 뭐예요?"라는 질문이다. 답을 받아야 다음 코드가 돌아가므로 모아 둘 수가 없다.

### 왜 그 전에 flush하나
쌓아 둔 INSERT를 안 보낸 채 조회하면, 방금 persist한 회원이 조회 결과에 빠진다. 그래서 조회 전에 쌓인 변경을 먼저 DB로 보내 결과가 맞게 한다. 하이버네이트는 조회하는 테이블과 관련된 변경이 있을 때만 flush한다. 실험에서 `Other` 조회 때는 `Member` INSERT가 나가지 않았다.

### 벌크 수정·삭제 JPQL
`update Member x set x.name = 'Z' where ...`도 `executeUpdate()`로 바로 나가고, 바뀐 행 수를 돌려준다. 다만 영속성 컨텍스트를 거치지 않는다. 실험에서 DB는 'Z'로 바뀌었지만 이미 읽어 둔 엔티티의 `name`은 그대로 'N'이었다. 그래서 벌크 연산 뒤에는 `em.clear()`로 비우고 다시 읽는다(Spring Data의 `@Modifying(clearAutomatically = true)`).

### `em.find()`와의 차이
`em.find()`는 ID로 찾는 것이라 영속성 컨텍스트에 있으면 DB에 안 간다. JPQL은 조건이 무엇이든 영속성 컨텍스트만으로 답을 알 수 없어서 항상 DB에 간다.

## 추가 질문: 관련 테이블일 때만 flush하는 것은 어느 버전부터인가, 그렇다면 `FlushModeType.COMMIT`은 왜 있나
최근에 생긴 동작이 아니다. 하이버네이트의 AUTO flush는 오래전(적어도 Hibernate 3 시절)부터 "이 쿼리가 읽는 테이블(query space)에 보낼 변경이 있는가"를 보고 flush를 정했다. 다만 옛 버전 소스로 직접 확인하지는 않았다. 7.4.13에서는 `DefaultAutoFlushEventListener`에서 확인했다.

그래도 COMMIT이 필요한 이유는 셋이다.

1. **"관련 있는지"를 알아내는 데도 비용이 든다.** 7.4.13의 `onAutoFlush`는 먼저 관리 중인 엔티티 전부를 변경 감지(`flushEverythingToExecutions`)해 보낼 SQL 목록을 만든다. 그다음 그 목록이 쿼리 테이블과 겹치는지(`areTablesToBeUpdated`) 본다. 겹치지 않으면 만든 목록을 버리고(`clearFromFlushNeededCheck`) SQL은 안 보낸다. 즉 SQL은 안 나가도 JPQL마다 전체 변경 감지는 한다. 엔티티 수천 개를 들고 JPQL을 반복하는 배치 작업에서는 이 비용이 커진다. COMMIT은 이 검사 자체를 건너뛴다.
2. **관련 있으면 flush가 일어나는데, 그것을 원하지 않을 때가 있다.** 조회 결과에 아직 안 보낸 변경이 반영되지 않아도 괜찮고, 대신 UPDATE가 일찍 나가 행 잠금을 일찍 잡거나, 다 만들지 않은 엔티티가 제약 위반으로 중간에 실패하는 일을 피하고 싶을 때다.
3. **COMMIT은 JPA 표준 옵션이다.** 표준은 AUTO에 대해 "쿼리 결과에 변경이 반영되게 하라"만 정한다. 관련 테이블만 보는 것은 하이버네이트의 최적화이고, 다른 구현체는 쿼리마다 전부 flush해도 표준 위반이 아니다. 표준은 구현체와 상관없이 "쿼리 때는 flush하지 말라"고 말할 수단이 필요하다.

비유: AUTO는 손님이 재료를 물을 때마다 주문표 전체를 훑어 관련 주문만 주방에 먼저 넘기는 방식이다. 넘길 게 없어도 훑는 수고는 든다. COMMIT은 "마감 때까지 주문표는 안 본다"는 방식이다.

## 이 프로젝트에서는
`SpringDataPaymentRepository.claimRecheck`처럼 `@Modifying` 쿼리는 바로 DB로 가고 바뀐 행 수(int)를 돌려준다. 결제 재확인 작업은 그 값이 1이면 "이 결제는 내가 맡았다"고 보고 진행한다(`PaymentRecheckService`).

## 면접 포인트
- 쓰기 지연 대상은 엔티티 상태 변경뿐이고, JPQL·네이티브 쿼리는 즉시 실행된다.
- JPQL 실행 전 자동 flush는 조회 결과에 아직 안 보낸 변경이 빠지지 않게 하려는 것이다.
- 벌크 연산은 영속성 컨텍스트를 우회하므로 실행 뒤 비워야 한다.
