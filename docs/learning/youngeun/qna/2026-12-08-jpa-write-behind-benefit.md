---
title: JPA가 SQL을 모았다가 한 번에 보내면 무엇이 좋은가
date: 2026-12-08
updated: 2026-12-08
asker: kye
level: 중급
tags: [jpa, hibernate, write-behind, jdbc-batch, lock]
---

# JPA가 SQL을 모았다가 한 번에 보내면 무엇이 좋은가

## 질문
JPA 장점 중 SQL을 한 번에 전송하는 것(쓰기 지연)은 어떤 이점이 있나. 트랜잭션이 커넥션을 쥐고 있는 한, SQL을 하나씩 보내나 한 번에 보내나 걸리는 시간은 같지 않나.

## 짧은 답
- 커넥션을 쥐는 시간은 거의 같다. 이 부분은 질문이 맞다.
- 다른 것은 두 가지다. 1) 네트워크 왕복 횟수: 묶어 보내면 "보내고 기다리기"를 한 번만 한다. 2) 행 잠금 시간: UPDATE를 커밋 직전에 보내면 행을 잠가 두는 시간이 짧아진다.
- 주의: 하이버네이트는 기본 설정에서 SQL을 커밋 때 "모아서" 보내긴 하지만 "한 번의 왕복으로 묶어" 보내지는 않는다. 묶으려면 `hibernate.jdbc.batch_size`를 켜야 하고, ID가 IDENTITY 방식이면 INSERT는 묶이지 않는다.

## 자세히

### 1. 왕복 횟수
SQL 하나를 보낼 때마다 "앱 → DB로 보내기 → DB 실행 → 결과 받기"를 한 번 한다. 이 중 DB 실행 시간은 묶든 안 묶든 비슷하지만, 오가는 시간(같은 데이터센터 안에서도 보통 0.1~1ms)은 SQL 수만큼 쌓인다.

비유: 편지 100통을 한 통씩 우체국에 100번 가서 부치는 것과 한 번에 들고 가서 부치는 것. 우체국 직원이 처리하는 시간은 같아도 오가는 시간이 다르다.

INSERT 100개: 따로 보내면 왕복 100번, JDBC 배치로 묶으면 왕복 1번(배치 크기 안에서). PostgreSQL 드라이버는 `reWriteBatchedInserts=true`를 주면 이것을 `INSERT ... VALUES (...), (...), ...` 한 문장으로 바꿔 더 빠르게 처리한다.

### 2. 잠금 시간
UPDATE를 보내는 순간 DB는 그 행을 잠그고 커밋까지 놓지 않는다. 다른 트랜잭션은 그 행을 고치려면 기다린다.
- 바로 보내는 방식: UPDATE → (다른 로직 수행 중에도 계속 잠금) → 커밋
- 쓰기 지연: (다른 로직) → 커밋 직전 UPDATE → 커밋. 잠금 시간이 짧다.
이 이점은 배치 설정이 없어도 생긴다.

### 3. 덤
- 같은 엔티티를 여러 번 고쳐도 변경 감지가 마지막 상태로 UPDATE 한 번만 만든다.
- 커밋 전에 예외가 나면 쓰기 SQL을 아예 보내지 않고 끝난다.

### 4. 묶이지 않는 경우
- `hibernate.jdbc.batch_size`가 없으면(기본값) 커밋 때 모은 SQL을 하나씩 보낸다. 왕복 이점은 없고 잠금 시간 이점만 남는다.
- `GenerationType.IDENTITY`: ID를 DB가 INSERT할 때 정하므로, 하이버네이트는 `persist()` 순간 INSERT를 바로 보내 ID를 받아야 한다. 그래서 쓰기 지연도 배치도 안 된다. 시퀀스(`SEQUENCE`, `allocationSize` 50 정도)로 바꾸면 미리 ID를 받아 두고 INSERT를 묶을 수 있다.
- JPQL 조회를 실행하면 결과가 맞도록 그 전에 모아 둔 SQL을 먼저 보낸다(flush).

## 추가 질문: 배치가 꺼져 있는데 하이버네이트는 왜 SQL을 모아 두나
가장 큰 이유는 "모아 두는 것"이 변경 감지 방식에서 자연스럽게 나오기 때문이다.

1. 바뀐 걸 늦게 알아챈다: `member.setName("B")`를 불러도 하이버네이트는 그 순간을 모른다(setter에 알림 장치가 없다). 처음 읽을 때 찍어 둔 스냅샷과 지금 객체를 flush 때 비교해서야 무엇이 바뀌었는지 안다. 그래서 UPDATE는 원래 flush 때 만들 수밖에 없다.
2. 여러 번 고쳐도 한 번만: 이름을 세 번 바꿔도 flush 때 마지막 상태로 UPDATE 한 번을 만든다. 바로 보냈다면 세 번 나갔다.
3. 순서 정리: flush 때 INSERT → UPDATE → (컬렉션 정리) → DELETE 순서로 정리해서 보낸다. 흔한 외래 키 순서 문제를 줄이지만, 아래 추가 질문처럼 유니크 제약에서는 오히려 문제가 될 수 있다.
4. 잠금 시간 단축과 쉬운 롤백: 앞에서 본 대로 행을 늦게 잠그고, 커밋 전에 실패하면 보낼 것이 없다.
5. 배치는 선택: 모아 둔 덕분에 `batch_size`만 켜면 바로 묶을 수 있다. 기본으로 켜지 않는 것은 IDENTITY에서 안 되고, 묶음 중 하나가 실패하면 어느 문장인지 찾기 어려운 등 상황에 따라 맞지 않을 수 있어서 사용자에게 맡긴 것으로 보인다.

정리: 왕복을 줄이려고 모으는 것이 아니라, "객체만 고치면 알아서 반영"하는 방식을 만들려다 보니 모으게 되고, 왕복 감소는 그 위에 얹을 수 있는 선택 기능이다.

## 추가 질문: 코드에서 DELETE → INSERT → UPDATE 순으로 했어도 INSERT → UPDATE → DELETE로 바꿔 보내나, 그러면 의도와 달라지지 않나
바꿔 보낸다. 하이버네이트는 호출 순서를 기록하지 않고, flush 때 할 일을 종류별로 모아 정해진 순서(INSERT → UPDATE → 컬렉션 정리 → DELETE)로 보낸다.

대부분은 결과가 같다. JPA에서 개발자가 적는 것은 "SQL 실행 순서"가 아니라 "커밋 때 객체들이 어떤 상태여야 하나"이기 때문이다. 서로 다른 행이면 A를 먼저 지우든 B를 먼저 넣든 커밋 뒤 테이블 모습은 같다. 같은 행이면 하이버네이트가 정리한다. 예를 들어 지웠던 객체를 다시 `persist()`하면 DELETE 예약을 취소한다.

이 순서를 고른 이유는 외래 키다. "새 행 만들기 → 기존 행이 새 행을 가리키게 고치기 → 연결 끊기 → 안 쓰는 행 지우기" 순서여야 중간에 존재하지 않는 행을 가리키는 순간이 없다. 회원을 새 팀으로 옮기고 옛 팀을 지우는 경우: 새 팀 INSERT → 회원 UPDATE(새 팀 가리킴) → 옛 팀 DELETE. 코드에서 옛 팀을 먼저 지웠어도 이 순서라 외래 키 오류가 안 난다.

결과가 달라지는 경우: 중간 상태를 DB가 검사할 때다. 대표가 유니크 제약이다.
```java
em.remove(oldUser);                            // email = a@x.com
em.persist(new User("a@x.com"));               // 같은 이메일로 새로 가입
// 커밋 시 INSERT가 먼저 나가서 유니크 제약 위반
```
코드 순서대로라면 문제없지만, INSERT가 DELETE보다 먼저 나가서 잠깐 같은 이메일이 두 개가 된다. 이때는 `em.remove(oldUser)` 뒤에 `em.flush()`를 불러 DELETE를 먼저 보내거나, 지우고 새로 만드는 대신 기존 행을 UPDATE한다.

## 추가 질문: 행을 지웠다가 다시 넣고, 다른 행이 그 행을 가리키게 고치면, 순서를 바꿨을 때 그 행이 사라지지 않나
사라지지 않는다. 하이버네이트는 "지웠다가 다시 넣는다"를 DELETE·INSERT 두 줄로 쌓아 두지 않고, 같은 행인지 먼저 확인해서 정리한다. 이 프로젝트가 쓰는 Hibernate 6.6.53의 이벤트 리스너 바이트코드로 확인했다.

1. 같은 객체를 다시 넣을 때: `em.remove(team)` 뒤 `em.persist(team)`
   - `DefaultPersistEventListener.entityIsDeleted`가 처리한다. 삭제 예약을 취소하고 다시 관리 상태로 돌린다.
   - DELETE도 INSERT도 나가지 않는다. 다른 행의 UPDATE만 나간다. 행은 그대로 있다.
2. 같은 id의 새 객체를 넣을 때: `em.remove(team)` 뒤 `em.persist(new Team(1L, ...))`(id를 직접 정하는 경우)
   - `AbstractSaveEventListener`가 같은 id가 삭제 예정(`Status.DELETED`)인 것을 보고 `forceFlush`로 그 DELETE를 그 자리에서 먼저 보낸다. 그다음 INSERT를 예약한다.
   - 실제 순서는 DELETE → INSERT → UPDATE가 되어 코드 의도와 같다. 삭제 예정이 아닌데 같은 id면 `NonUniqueObjectException`을 던진다.
3. 새 id로 넣을 때(IDENTITY 등): 새 행은 다른 행이라 순서를 바꿔도 결과가 같다. 옛 행을 아직 누가 가리키고 있다면 마지막 DELETE에서 외래 키 오류가 나고 트랜잭션 전체가 롤백된다.

정리: 순서 정렬은 "서로 다른 행"에 대해서만 일어나고, 같은 행에 대한 충돌은 하이버네이트가 먼저 정리한다. 정리하지 못한 충돌(유니크 제약, 남은 외래 키)은 데이터가 조용히 사라지는 대신 오류와 롤백으로 끝난다.

참고: `hibernate.order_inserts`·`order_updates`는 다른 설정이다. 같은 종류(INSERT끼리) 안에서 엔티티 타입별로 묶어 정렬해 배치가 잘 묶이게 한다.

## 추가 질문: INSERT나 UPDATE를 보내도 DB가 답을 주나
준다. 조회 결과(행)는 없지만 "몇 행이 바뀌었는지" 또는 오류를 돌려준다.
- PostgreSQL은 완료 메시지로 `INSERT 0 1`, `UPDATE 3`, `DELETE 0` 같은 결과를 보낸다.
- JDBC에서는 `executeUpdate()`가 이 숫자를 `int`로 돌려준다. 배치는 `executeBatch()`가 문장마다 숫자를 담은 배열을 돌려준다.
- 제약 위반, 잠금 대기 시간 초과 같은 실패도 이 답으로 온다.

JDBC는 답이 올 때까지 기다리는 방식이라, 쓰기 SQL도 하나 보낼 때마다 왕복이 생긴다. 앞에서 말한 왕복 비용이 INSERT·UPDATE에도 그대로 드는 이유다.

이 숫자를 쓰는 곳
- 하이버네이트 확인: UPDATE·DELETE가 1행을 바꿨는지 본다. 0이면 그 사이 다른 트랜잭션이 행을 지웠거나 버전이 달라진 것이라 `OptimisticLockException`(또는 `StaleStateException`)을 던진다.
- IDENTITY ID: INSERT의 답으로 DB가 만든 새 ID도 받는다(PostgreSQL은 `RETURNING id`). 그래서 IDENTITY는 INSERT를 바로 보내야 한다.
- 조건부 UPDATE: `payment-service`의 `SpringDataPaymentRepository.claimRecheck`는 `WHERE id = :id AND status = :status AND next_check_at <= :now`로 UPDATE하고 `int`를 돌려받는다. 1이면 이 작업자가 재확인 작업을 차지한 것이고, 0이면 다른 작업자가 먼저 가져간 것이다. 바뀐 행 수가 "내가 이겼나"의 답이 된다.

## 추가 질문: JDBC 배치로 보내면 답은 어떻게 오나
문장마다 답이 따로 오지만, 한꺼번에 몰아서 온다.

```java
ps.setLong(1, 1L); ps.addBatch();
ps.setLong(1, 2L); ps.addBatch();
ps.setLong(1, 3L); ps.addBatch();
int[] counts = ps.executeBatch();   // 예: [1, 1, 1]
```

- 보내기: PostgreSQL 드라이버는 INSERT 세 개를 기다림 없이 이어서 보내고 마지막에 "이제 답 줘"(Sync)를 한 번 붙인다.
- 받기: DB는 문장마다 `INSERT 0 1` 완료 메시지를 만들어 한꺼번에 돌려준다. 드라이버가 이것을 순서대로 `int[]`에 담는다.
- 배치가 아주 크면 드라이버가 몇 번에 나눠 보낼 수 있다. 그래도 문장 수보다 왕복이 훨씬 적다.
- `reWriteBatchedInserts=true`면 여러 INSERT를 `VALUES (...), (...), (...)` 한 문장으로 바꿔 보낸다. 이때는 문장별 숫자를 알 수 없어 배열에 `-2`(`Statement.SUCCESS_NO_INFO`, "성공했지만 몇 행인지 모름")가 들어간다.
- 중간에 하나가 실패하면 `BatchUpdateException`이 나고 `getUpdateCounts()`로 어디까지 됐는지 볼 수 있다. PostgreSQL은 오류가 난 트랜잭션의 나머지 문장을 모두 거부하므로 결국 트랜잭션 전체를 롤백한다.

통신 비용이 줄어드는 것은 맞다. 다만 줄어드는 것은 "오가는 시간"이고, DB가 문장을 실행하는 시간은 그대로다. 그래서 작은 SQL이 많고 앱과 DB 사이가 멀수록 효과가 크다. `reWriteBatchedInserts`는 문장 하나로 합치므로 DB의 문장 처리 부담도 조금 줄인다.

## 이 프로젝트에서는
- 모든 엔티티가 `GenerationType.IDENTITY`이고 `hibernate.jdbc.batch_size` 설정이 없다. 그래서 INSERT는 하나씩 바로 나간다.
- 좌석 선점 병목 분석에서 이미 다뤘다. `docs/design/reservation/k6-seathold-bottleneck-plan.md`의 B4(예매 좌석 INSERT를 묶지 못해 좌석 수만큼 왕복), `docs/learning/kwonwoo/qna/2026-11-13-seathold-senior-improvements.md`의 "쓰기 왕복을 묶는다"(시퀀스 + `batch_size` + `order_inserts` + `reWriteBatchedInserts`).

## 면접 포인트
- "쓰기 지연의 이점은?" → 왕복 횟수 감소(JDBC 배치를 켰을 때)와 행 잠금 시간 단축. 커넥션 점유 시간은 크게 줄지 않는다.
- "IDENTITY에서 배치 INSERT가 안 되는 이유는?" → INSERT를 실행해야 ID를 알 수 있어 `persist()` 때 즉시 실행하기 때문.

## 참고
- Hibernate ORM 문서 "Batching"(`hibernate.jdbc.batch_size`, IDENTITY 제약)
- PostgreSQL JDBC 드라이버 `reWriteBatchedInserts` 설정
