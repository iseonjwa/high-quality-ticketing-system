---
title: persist 뒤에 필드를 바꾸면 INSERT 하나인가, INSERT와 UPDATE 둘인가
date: 2026-12-09
updated: 2026-12-09
asker: kye
level: 기초
tags: [jpa, hibernate, dirty-checking, snapshot, persist, flush, write-behind]
---

# persist 뒤에 필드를 바꾸면 INSERT 하나인가, INSERT와 UPDATE 둘인가

## 질문
엔티티가 영속성 컨텍스트에 처음 들어올 때 스냅샷을 찍고, 커밋할 때 비교해 다르면 UPDATE를 보낸다고 한다. 그러면 새 엔티티를 `em.persist(member)` 한 뒤 `name`을 바꾸면, 처음 상태의 INSERT와 바뀐 뒤의 UPDATE가 둘 다 나가나, 아니면 바뀐 최종 상태로 INSERT 하나만 나가나.

## 짧은 답
INSERT(처음 상태)와 UPDATE(바뀐 상태) 두 개가 나간다. 하이버네이트는 `persist()` 하는 순간의 값으로 INSERT를 만들어 쓰기 지연 저장소에 넣어 두고, 같은 값을 스냅샷으로도 찍는다. 커밋 때 스냅샷과 지금 값을 비교해 다르니 UPDATE를 하나 더 만든다.

## 자세히

### 실제로 돌려 본 결과
Hibernate 7.4.13(이 프로젝트 버전), H2로 실험했다. 코드는 아래와 같다.

```java
em.getTransaction().begin();
Member m = new Member(1L, "A");
em.persist(m);        // 이 순간 SQL은 아직 안 나감
m.setName("B");
em.getTransaction().commit();
```

```
persist 직후: (없음)
커밋 때:      insert into Member (name,id) values (?,?)    -- name = "A"
             update Member set name=? where id=?           -- name = "B"
```

INSERT를 보내는 것은 커밋 때인데도 최종 값 "B"가 아니라 persist 때의 값 "A"로 들어간다.

### 왜 이렇게 되나
택배 접수에 비유하면 쉽다.
1. `persist()`: 그 순간의 물건 상태를 사진(값 배열) 찍어 "INSERT 송장"을 써서 접수함에 넣는다. 같은 사진을 스냅샷으로도 보관한다.
2. `setName("B")`: 물건을 바꿨지만 이미 써 둔 송장은 그대로다.
3. 커밋(flush): 먼저 스냅샷과 지금 물건을 비교한다(변경 감지). 다르니 "UPDATE 송장"을 하나 더 쓴다. 그다음 송장을 순서대로 보낸다. INSERT 송장에는 사진 속 "A"가, UPDATE 송장에는 "B"가 적혀 있다.

하이버네이트는 이미 접수한 INSERT 송장을 고쳐 쓰지 않는다. INSERT와 변경 감지를 따로 처리하는 단순한 구조라서다.

### ID 전략이 IDENTITY면
`@GeneratedValue(strategy = IDENTITY)`는 ID를 DB가 만들어 주므로 `persist()` 순간에 INSERT가 바로 나간다. 결과는 같다. INSERT("A")가 먼저 나가고, 커밋 때 UPDATE("B")가 나간다.

### 하나로 줄이려면
- 값을 다 정한 뒤에 `persist()` 한다. 가장 간단하고 일반적이다.
- 생성자나 정적 팩토리에서 필요한 값을 다 받게 만들면 자연스럽게 이렇게 된다.

## 추가 질문: 어차피 커밋 때 보내는데, 왜 커밋 때 최종 상태로 INSERT 하나만 만들지 않나
그렇게 만들 수도 있었다. JPA 표준은 SQL을 몇 개 보낼지 정하지 않으므로 이것은 하이버네이트의 설계 선택이다. 하이버네이트 공식 문서가 이유를 따로 밝히지는 않아서, 아래는 코드 구조로 본 이유다.

1. **persist는 "그 순간 저장을 결정한 사건"이다.** `persist()` 안에서 `@PrePersist` 콜백과 하이버네이트 `Interceptor.onPersist`가 그 순간의 값 배열을 보고 바꿀 수 있다(예: 생성 시각, 생성자 채우기). INSERT는 이렇게 처리가 끝난 값으로 만든다. 커밋 때 다시 값을 읽으면 이 단계를 거친 값과 엇갈릴 수 있다.
2. **IDENTITY는 어차피 미룰 수 없다.** ID를 DB가 만들어 주므로 persist 순간에 INSERT를 보내야 ID를 안다. 이때는 커밋 뒤 변경이 UPDATE일 수밖에 없다. 하이버네이트는 IDENTITY와 시퀀스를 같은 방식으로 다루려고 "persist 때 INSERT 작업을 만든다"로 통일했다.
3. **구조가 단순해진다.** persist 뒤 엔티티는 DB에서 읽어 온 엔티티와 똑같이 "스냅샷이 있는 관리 대상"이 된다. 그 뒤 변경은 모두 같은 변경 감지 한 곳에서 처리한다. "아직 INSERT 전인 엔티티는 INSERT 값을 고쳐 쓴다"는 예외 규칙을 따로 두지 않는다.

대가는 UPDATE 한 번이다. 결과(DB에 남는 최종 값)는 같고, 값을 다 정한 뒤 persist 하면 피할 수 있어서 하이버네이트는 단순한 쪽을 택한 것으로 볼 수 있다.

## 추가 질문: IDENTITY는 persist 순간에 INSERT를 보낸다는 것이 무슨 뜻인가, 아직 DB에 안 보내지 않나
IDENTITY일 때는 정말로 persist 순간에 DB로 INSERT를 보낸다. 쓰기 지연의 예외다. 위 실험에서도 IDENTITY 엔티티는 `persist` 직후에 이미 INSERT가 나가 있었다.

```
시퀀스·직접 지정 ID:  persist 직후 SQL 없음       → 커밋 때 INSERT
IDENTITY:            persist 직후 INSERT 나감   → 커밋 때는 UPDATE만
```

이유는 영속성 컨텍스트가 엔티티를 ID로 찾아 두는 보관함이라서다. 사물함에 넣으려면 사물함 번호(ID)가 있어야 한다. `persist()`가 끝나면 엔티티는 관리 대상이 되어야 하므로 그 순간 ID가 필요하다.
- 시퀀스: INSERT 없이 `select nextval(...)`로 번호만 먼저 받아 온다. 그래서 INSERT는 커밋 때까지 미룰 수 있다.
- IDENTITY: 번호는 DB가 행을 넣을 때 정한다(PostgreSQL의 `serial`·`identity`, MySQL의 `AUTO_INCREMENT`). 번호를 알려면 INSERT를 해야 하므로, persist 순간에 INSERT를 보내고 돌아온 ID를 받는다.

그래서 IDENTITY에서는 "커밋 때 최종 값으로 INSERT 하나"가 애초에 불가능하다. 이 경우가 이미 있으니, 하이버네이트는 시퀀스에서도 persist 때의 값으로 INSERT 작업을 만들어 두는 방식으로 맞춘 것으로 볼 수 있다. IDENTITY는 INSERT를 미룰 수 없어 JDBC 배치로 묶이지도 않는다.

## 추가 질문: flush 때 스냅샷도 새 값으로 바뀌나
바뀐다. flush가 UPDATE를 DB에 보낸 뒤, 스냅샷을 방금 보낸 값으로 바꿔 둔다. 스냅샷은 "DB에 지금 들어 있다고 알고 있는 값"이기 때문이다. 바꾸지 않으면 다음 flush에서 같은 차이를 또 발견해 같은 UPDATE를 다시 보낸다.

Hibernate 7.4.13, H2로 돌려 본 결과다.

```java
em.persist(new Member(1L, "A"));
em.flush();          // insert (name = A)        스냅샷 A
m.setName("B");
em.flush();          // update (name = B)        스냅샷 B로 바뀜
em.flush();          // 아무것도 안 나감         스냅샷 B = 현재 B
m.setName("C");
commit();            // update (name = C)        스냅샷 C로 바뀜
```

세 번째 flush에서 SQL이 나가지 않은 것이 스냅샷이 바뀌었다는 증거다. 코드로는 `EntityUpdateAction`이 UPDATE를 실행한 뒤 `EntityEntry.postUpdate(엔티티, 보낸 값, 버전)`를 불러 스냅샷(`loadedState`)을 보낸 값으로 바꾼다. INSERT도 같아서, persist 때 찍은 값이 곧 INSERT로 보낸 값이고 그것이 스냅샷이다.

flush는 트랜잭션을 끝내지 않는다. 롤백되면 DB는 flush 전으로 돌아가지만 스냅샷은 되돌아가지 않는다. 그래서 롤백한 영속성 컨텍스트를 그대로 쓰면 안 된다. 스프링은 OSIV가 꺼져 있으면 롤백 뒤 EntityManager를 닫고, OSIV가 켜져 있으면 닫지 않는 대신 `clear()`로 비운다(아래 추가 질문).

## 추가 질문: OSIV를 켜도 롤백하면 EntityManager를 닫나
닫지 않는다. 비운다(`clear()`). 닫는 것은 요청이 끝날 때다. Spring ORM 7.0.10 `JpaTransactionManager` 바이트코드로 확인했다.

| | 롤백 직후 | EntityManager가 닫히는 때 |
|---|---|---|
| OSIV 끔 | 롤백 | 트랜잭션 정리 때 바로 닫음(트랜잭션이 만든 EntityManager라서) |
| OSIV 켬 | 롤백 후 `em.clear()` | 요청 끝 `afterCompletion` |

- `doRollback`: 롤백한 뒤 "이 트랜잭션이 새로 만든 EntityManager인가"(`isNewEntityManagerHolder`)를 본다. 아니면(OSIV가 미리 만들어 둔 것이면) `clear()`를 부른다. 스냅샷과 관리 중인 엔티티를 모두 버려, 롤백된 값이 남아 있다가 다음 flush에 섞이는 일을 막는다.
- `doCleanupAfterCompletion`: 새로 만든 EntityManager일 때만 닫는다. OSIV가 만든 것은 OSIV 인터셉터가 요청 끝에 닫는다.

그래서 OSIV가 켜져 있으면 롤백 뒤에도 커넥션 반납은 요청 끝까지 미뤄진다. 비워진 뒤라 컨트롤러가 들고 있던 엔티티는 준영속이 되고, 그 엔티티의 지연 로딩은 실패할 수 있다.

## 이 프로젝트에서는
엔티티 ID는 모두 `GenerationType.IDENTITY`다. 그래서 이 프로젝트에서 `save()`(persist)는 그 순간 INSERT를 보낸다. 엔티티는 대부분 생성자·정적 팩토리로 값을 다 채운 뒤 저장한다. 만든 직후 같은 트랜잭션에서 값을 또 바꾸는 코드가 있으면 UPDATE가 한 번 더 나간다는 점을 기억해 둔다.

## 면접 포인트
- 변경 감지는 "스냅샷 대 현재 값" 비교일 뿐이고, 새 엔티티도 persist 때 스냅샷이 생긴다. 그래서 persist 뒤 수정은 UPDATE로 이어진다.
- INSERT 값은 flush 때가 아니라 persist 때 정해진다.

## 참고
- Hibernate 7.4.13 `AbstractSaveEventListener`: persist 때 `persister.getValues(entity)`로 만든 값 배열을 `EntityInsertAction`과 영속성 컨텍스트 항목(스냅샷)에 함께 넘긴다(javap로 확인).
- 같은 클래스에서 persist 때 `CallbackRegistry.preCreate`(`@PrePersist`)와 `Interceptor.onPersist`(값 배열을 바꿀 수 있음)를 부른다(javap로 확인).
