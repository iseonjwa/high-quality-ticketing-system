---
title: EntityManager란 무엇인가, 커넥션을 붙잡는 역할인가
date: 2026-12-08
updated: 2026-12-08
asker: kye
level: 기초
tags: [jpa, entity-manager, persistence-context, connection, transaction]
---

# EntityManager란 무엇인가, 커넥션을 붙잡는 역할인가

## 질문
EntityManager는 정확히 무엇인가. JPA에서 커넥션을 붙잡는 역할인가.

## 짧은 답
- EntityManager는 엔티티를 저장·조회·수정·삭제하는 JPA의 작업 창구다. `persist`, `find`, `remove`, `createQuery`를 여기서 부른다.
- 핵심은 커넥션이 아니라 영속성 컨텍스트다. EntityManager 하나가 자기만의 영속성 컨텍스트(1차 캐시, 처음 상태 스냅샷, 보낼 SQL 모음)를 가진다.
- 커넥션은 SQL을 보낼 때 커넥션 풀에서 빌려 쓰고, 트랜잭션이 끝나면 돌려준다. 트랜잭션 동안 들고 있기는 하지만 그것이 존재 이유는 아니다.

## 자세히

### 비유
- EntityManagerFactory: 은행 본점. 앱에 하나, 만들기 비싸고 모두가 같이 쓴다.
- EntityManager: 창구 직원. 손님(트랜잭션) 한 명을 맡는다.
- 영속성 컨텍스트: 그 직원 책상 위 장부. 이미 꺼낸 엔티티, 처음 모습, 아직 안 보낸 변경이 적혀 있다.
- 커넥션: 금고로 가는 통로. 실제로 DB에 갈 일이 생기면 빌려서 쓰고, 업무가 끝나면 반납한다.

### 하는 일
| 메서드 | 하는 일 |
|---|---|
| `persist(e)` | 새 엔티티를 장부에 올린다(INSERT 예약, IDENTITY면 바로 INSERT) |
| `find(Type, id)` | 장부(1차 캐시)에 있으면 그대로, 없으면 SELECT |
| `remove(e)` | DELETE 예약 |
| `createQuery(jpql)` | JPQL 실행. 실행 전에 모아 둔 변경을 먼저 보낸다(flush) |
| `flush()` | 모아 둔 SQL을 지금 보낸다 |

수정 메서드는 없다. 장부에 있는 엔티티의 필드를 바꾸면 flush 때 스냅샷과 비교해 UPDATE를 만든다(변경 감지).

### 스프링에서는
- 개발자가 `EntityManager`를 직접 만들거나 닫지 않는다. 주입받는 것은 프록시이고, 부를 때마다 "지금 트랜잭션에 묶인 진짜 EntityManager"로 넘겨 준다. 그래서 여러 스레드가 같은 필드를 써도 안전하다(진짜 EntityManager는 스레드 간에 공유하면 안 된다).
- `@Transactional`이 시작되면 진짜 EntityManager와 영속성 컨텍스트가 생기고, 커밋할 때 flush한 뒤 닫힌다. 커넥션도 이때 돌려준다.
- `JpaRepository`도 안에서는 EntityManager를 부른다. `save`는 `persist`나 `merge`, `findById`는 `find`다.

## 추가 질문: EntityManager 하나가 커넥션을 여러 개 쥐기도 하나
동시에 두 개를 쥐지는 않는다. DB 트랜잭션은 커넥션 하나 위에서만 존재해서, 커넥션 1에서 연 트랜잭션을 커넥션 2에서 커밋할 수 없다. 그래서 트랜잭션 하나 동안은 커넥션 하나를 처음부터 끝까지 쓴다.

시간 순서로 바꿔 쥐는 것은 가능하다. 아래 "커넥션은 언제 쥐고 놓나"를 본다.

## 추가 질문: 스프링 없이 JPA만 쓸 때 EntityManager는 커넥션을 언제 쥐고 놓나
Hibernate 6.6.53, 기본 설정, 스프링 없이 `EntityTransaction`을 쓰는 경우다. 이 프로젝트가 받은 hibernate-core 바이트코드(`AbstractLogicalConnectionImplementor.begin`, `LogicalConnectionManagedImpl`)로 확인했다.

```java
EntityManager em = emf.createEntityManager();   // 1. 안 쥔다
EntityTransaction tx = em.getTransaction();     // 2. 안 쥔다(트랜잭션 객체를 받을 뿐)
tx.begin();                                     // 3. 여기서 쥔다
em.persist(member);
tx.commit();                                    // 4. 여기서 풀에 돌려준다

tx.begin();                                     // 5. 다시 빌린다(다른 커넥션일 수 있다)
...
tx.commit();                                    // 6. 다시 돌려준다
em.close();
```

1. `createEntityManager()`: 커넥션을 빌리지 않는다. 기본 방식이 "필요할 때 빌린다"(delayed acquisition)여서다.
2. `getTransaction()`: 트랜잭션을 조작할 객체만 돌려준다. DB에는 아무 일도 없다.
3. `begin()`: 여기서 빌린다. JDBC로 트랜잭션을 시작하는 방법이 `connection.setAutoCommit(false)`라서, 이것을 부르려면 커넥션이 있어야 한다.
4. `commit()`·`rollback()`: 끝나면 커넥션을 풀에 돌려준다. 기본 방식의 나머지 반쪽이 "트랜잭션이 끝나면 놓는다"(release after transaction)다.
5. 같은 EntityManager로 다시 `begin()`하면 풀에서 다시 빌린다. 풀이 어떤 커넥션을 줄지 정하므로, 처음과 다른 커넥션일 수 있다. 즉 EntityManager A가 커넥션 1을 쥐었다 놓고 커넥션 2를 쥐었다 놓는 일이 실제로 있다. 영속성 컨텍스트(1차 캐시)는 EntityManager에 붙어 있으므로 커넥션이 바뀌어도 그대로 남는다.

예외
- `hibernate.connection.provider_disables_autocommit=true`: 풀이 이미 autocommit을 꺼 둔 커넥션을 준다고 알려 주는 설정이다. 그러면 `begin()`에서 `setAutoCommit`을 부를 필요가 없어, 첫 SQL을 보낼 때까지 빌리기를 미룬다. 커넥션을 쥐는 시간을 줄이려고 쓴다.
- 트랜잭션 없이 `em.find()` 같은 SQL을 보내면 그때 빌리고, 기본 방식에서는 SQL이 끝나도 놓지 않는다. 다음 트랜잭션이 끝나거나 `em.close()`할 때 돌려준다.

스프링에서는 보통 트랜잭션마다 EntityManager를 새로 만들고 닫으므로, EntityManager 하나가 커넥션을 바꿔 쥐는 일은 드물다.

## 추가 질문: 스프링에서는 커넥션을 언제 쥐나
기본 설정이면 `@Transactional` 메서드 본문이 시작되기 전, 프록시가 트랜잭션을 여는 순간에 쥔다. 메서드가 끝나고 커밋·롤백한 뒤 돌려준다. Spring ORM 7.0.10의 `JpaTransactionManager.doBegin`, `HibernateJpaVendorAdapter` 바이트코드로 확인했다.

```
프록시가 호출을 받음
 → JpaTransactionManager.doBegin
    1. 이 트랜잭션용 EntityManager를 새로 만든다      (아직 커넥션 없음)
    2. em.getTransaction().begin()                  (여기서 커넥션을 빌려 setAutoCommit(false))
 → 내 메서드 본문 실행
 → commit 또는 rollback
 → EntityManager를 닫으며 커넥션 반납
```

스프링 없이 쓸 때와 비교
- `begin()`에서 빌리는 것은 같다. 스프링이 `begin()`을 대신 부를 뿐이다.
- 반납 시점: 스프링은 `hibernate.connection.handling_mode`를 `DELAYED_ACQUISITION_AND_HOLD`(필요할 때 빌리고 EntityManager가 닫힐 때까지 쥔다)로 정한다. 스프링은 트랜잭션이 끝나면 EntityManager를 닫으므로 결과적으로 트랜잭션 끝에 반납한다.

달라지는 경우
- 이미 트랜잭션 안에서 다른 `@Transactional` 메서드를 부르면(기본 전파 `REQUIRED`) 새로 빌리지 않고 바깥 트랜잭션의 커넥션을 같이 쓴다. `REQUIRES_NEW`면 하나를 더 빌린다(아래 절).
- `@Transactional` 없이 `JpaRepository` 메서드를 부르면 리포지토리 구현(`SimpleJpaRepository`)에 붙은 `@Transactional`이 그 메서드 하나만큼 빌리고 돌려준다. 서비스에서 리포지토리를 세 번 부르면 세 번 빌리고 돌려준다.
- OSIV(`spring.jpa.open-in-view=true`, 스프링 부트 기본값): EntityManager가 HTTP 요청 내내 살아 있다. 처음 커넥션을 쓴 뒤 EntityManager가 닫히는 요청 끝까지 쥐고 있어서, 화면을 그리거나 외부 API를 기다리는 동안에도 커넥션을 놓지 않는다.
- `hibernate.connection.provider_disables_autocommit=true`와 커넥션 풀의 auto-commit 끄기를 함께 설정하면 `begin()`에서 빌리지 않고 첫 SQL 때 빌린다. 메서드 앞부분에 DB와 상관없는 일이 길 때 커넥션을 쥐는 시간을 줄인다.

이 프로젝트에서는 `config-repo/application.yml`에서 `spring.jpa.open-in-view: false`로 OSIV를 껐다. 그래서 커넥션은 트랜잭션 동안만 쥔다. 좌석 선점의 `SyncSeatHoldService`가 `@Transactional` 대신 `TransactionTemplate`으로 트랜잭션 범위를 잘게 잡는 것도, Redis 정리나 토큰 서명처럼 DB와 상관없는 일을 하는 동안 커넥션을 쥐지 않으려는 것이다.

## 추가 질문: OSIV란 무엇이고, EntityManager는 언제 만들어지나
OSIV는 Open Session In View의 줄임말이다(JPA식으로는 Open EntityManager In View). "화면(View)을 만드는 단계까지 EntityManager를 열어 둔다"는 뜻이다. 옛날 서버가 HTML 화면을 그릴 때 지연 로딩을 쓰려고 생긴 이름이고, 지금은 JSON 응답을 만드는 단계까지로 이해하면 된다.

EntityManager가 만들어지는 때는 OSIV에 따라 다르다.

| | EntityManager 생성 | EntityManager 닫힘 | 요청 하나에 몇 개 |
|---|---|---|---|
| OSIV 끔 | `@Transactional` 메서드 직전(트랜잭션 시작 때) | 커밋·롤백 직후 | 트랜잭션마다 하나 |
| OSIV 켬 | HTTP 요청이 컨트롤러에 들어오기 전 | 요청 처리가 끝난 뒤 | 요청 전체에 하나 |

- OSIV 끔: `JpaTransactionManager`가 트랜잭션을 열 때 새 EntityManager를 만든다. 서비스에서 트랜잭션을 두 번 열면 EntityManager도 두 번 만들어진다.
- OSIV 켬: 인터셉터가 요청 시작 때 미리 하나 만들어 스레드에 붙여 둔다. `@Transactional`이 시작되면 `JpaTransactionManager`가 이것을 찾아 새로 만들지 않고 그대로 쓴다. 트랜잭션이 여러 번 열려도 같은 EntityManager다.
- HTTP 요청이 아닌 곳(`@Scheduled`, `@KafkaListener`)에는 OSIV 인터셉터가 없으므로 언제나 트랜잭션마다 만든다.

## 추가 질문: OSIV가 켜져 있으면 "요청이 끝날 때까지" 쥔다는 것은 응답을 보내고 연결이 끊어질 때까지인가
연결(TCP)이 끊어질 때까지가 아니라, 스프링이 그 요청 처리를 마칠 때까지다. 응답 본문(JSON)을 다 만들어 내보낸 직후다. TCP 연결은 keep-alive로 그 뒤에도 남아 있을 수 있지만 커넥션 반납과는 상관없다.

OSIV는 `OpenEntityManagerInViewInterceptor`라는 인터셉터다.
- 요청이 컨트롤러에 들어가기 전(`preHandle`): EntityManager를 만들어 이 요청 스레드에 붙여 둔다. 아직 커넥션은 없다.
- 요청 처리가 끝난 뒤(`afterCompletion`): EntityManager를 닫는다. 이때 커넥션을 돌려준다.

```
요청 도착
 ├ preHandle: EntityManager 생성 (커넥션 없음)
 ├ 컨트롤러 → 서비스 @Transactional 시작: 커넥션 빌림
 │   └ 서비스 끝, 커밋 ......................... 커넥션을 놓지 않음 (EntityManager가 아직 열려 있음)
 ├ 컨트롤러가 외부 API 호출 3초 대기 ............ 계속 쥐고 있음
 ├ 응답 객체를 JSON으로 변환 (지연 로딩 SQL 가능) . 계속 쥐고 있음
 ├ 응답 내보냄
 └ afterCompletion: EntityManager 닫음 → 커넥션 반납
```
OSIV가 꺼져 있으면 서비스 트랜잭션이 커밋될 때 EntityManager를 닫으므로 그 자리에서 반납한다.

왜 이렇게 하나: 컨트롤러나 JSON 변환 중에 `order.getMember().getName()` 같은 지연 로딩을 해도 오류(`LazyInitializationException`)가 나지 않게 하려는 것이다. EntityManager가 살아 있어야 지연 로딩 SQL을 보낼 수 있다.

대가: 트랜잭션이 끝난 뒤의 일(외부 API 대기, 응답 변환) 동안에도 커넥션을 쥔다. 트래픽이 몰리면 커넥션 풀이 빨리 바닥난다. 스프링 부트도 OSIV를 켜 둔 채 따로 설정하지 않으면 시작할 때 경고를 남긴다. 이 프로젝트는 꺼 두었다.

## 추가 질문: OSIV가 켜져 있어도 EntityManager가 닫힐 때 커넥션을 반납하나
그렇다. 규칙은 OSIV와 상관없이 하나다. 스프링이 정한 `DELAYED_ACQUISITION_AND_HOLD`에 따라 "처음 쓸 때 빌리고, EntityManager가 닫힐 때 돌려준다". OSIV가 바꾸는 것은 EntityManager가 닫히는 시점뿐이다.

| | EntityManager가 닫히는 때 | 그래서 반납 시점 |
|---|---|---|
| OSIV 끔 | 트랜잭션 커밋·롤백 직후 | 트랜잭션 끝 |
| OSIV 켬 | `afterCompletion`(요청 처리 끝) | 요청 끝. 중간에 트랜잭션이 커밋돼도 반납하지 않는다 |

덧붙임
- 반납은 커넥션을 끊는 것이 아니라 커넥션 풀(HikariCP)에 돌려주는 것이다. 다른 요청이 바로 다시 빌려 쓴다.
- 컨트롤러에서 예외가 나도 `afterCompletion`은 불리므로 반납된다.
- 요청 동안 DB를 한 번도 쓰지 않았으면 빌린 적이 없으니 반납할 것도 없다.
- 트랜잭션이 롤백돼도 OSIV가 켜져 있으면 EntityManager를 닫지 않고 비우기만 한다(`clear()`). 그래서 반납은 역시 요청 끝이다(`2026-12-09-persist-then-modify-insert-update.md` 참고).

## 추가 질문: OSIV를 끄면 컨트롤러에서 지연 로딩할 때 오류가 나나
아직 읽지 않은 연관 객체를 건드리면 오류가 난다. 트랜잭션이 끝나며 EntityManager가 닫혀서, 프록시가 SQL을 보낼 곳이 없기 때문이다.
```
org.hibernate.LazyInitializationException: could not initialize proxy - no Session
```

오류가 나지 않는 경우
- 서비스 안(트랜잭션 안)에서 이미 읽어 둔 연관 객체: `join fetch`로 함께 가져왔거나 서비스에서 한 번 건드렸으면 이미 채워져 있다.
- 프록시의 id만 꺼낼 때: `order.getMember().getId()`는 하이버네이트가 프록시에 들고 있는 id를 돌려주므로 SQL이 필요 없다.

대처 방법
1. 트랜잭션 안에서 DTO로 바꿔 내보낸다(가장 흔함). 컨트롤러는 엔티티를 받지 않는다.
2. 필요한 연관 객체를 쿼리에서 함께 가져온다(`join fetch`, `@EntityGraph`).
3. `hibernate.enable_lazy_load_no_trans=true`로 트랜잭션 밖 지연 로딩을 허용할 수 있지만, 지연 로딩마다 임시 커넥션을 따로 열어 N+1과 커넥션 낭비가 생기므로 권하지 않는다.

이 프로젝트의 예: `ConcertDetailReader.read`는 `@Transactional(readOnly = true)` 안에서 `findByConcertIdWithVenue`(JPQL `join fetch s.venue`)로 회차와 공연장을 함께 읽고, `ConcertDetail.of(...)`로 값 객체로 바꿔 돌려준다. 주석도 "엔티티는 트랜잭션 안에서 값으로 바꿔 내보낸다"고 적혀 있다. 1번과 2번을 함께 쓴 것이다.

## 추가 질문: `Schedule.venue`는 원래 지연 로딩이고, `join fetch`로 즉시 로딩하는 것인가
그렇다. `Schedule`의 매핑은 지연 로딩이다.
```java
@ManyToOne(fetch = FetchType.LAZY, optional = false)
private Venue venue;
```
`findByConcertIdWithVenue`의 JPQL `select s from Schedule s join fetch s.venue ...`는 이 쿼리에서만 공연장을 SQL 한 번(JOIN)에 함께 가져온다. 결과의 `s.venue`는 프록시가 아니라 이미 채워진 진짜 `Venue`다.

용어를 나누면
- 즉시 로딩(`FetchType.EAGER`): 매핑 설정. 이 엔티티를 어떻게 가져오든 항상 연관 객체를 같이 가져온다.
- 페치 조인(`join fetch`): 쿼리 문법. 그 쿼리 한 번만 같이 가져온다. 매핑은 그대로 LAZY다.

결과(이 쿼리로 읽은 회차의 공연장이 채워져 있음)는 같지만 범위가 다르다. 다른 쿼리(`findById` 등)로 회차를 읽으면 공연장은 여전히 프록시다.

왜 매핑을 EAGER로 하지 않고 LAZY + 필요할 때 페치 조인으로 하나
- EAGER는 필요 없을 때도 늘 공연장을 읽는다.
- JPQL로 회차 목록을 읽으면 EAGER여도 JOIN을 쓰지 않고, 회차를 읽은 뒤 공연장마다 SELECT를 따로 보낸다(N+1). JPQL은 쓰인 그대로 SQL로 번역되고, EAGER 설정은 그 뒤에 따로 채우는 방식이라서다.
- 그래서 실무 기본은 "모든 연관은 LAZY, 같이 필요한 쿼리에서만 페치 조인"이다.

## 추가 질문: 커넥션은 스레드가 잡는 것 아닌가, EntityManager가 잡는다는 것은 무슨 뜻인가
"쥔다"는 어떤 객체가 풀에서 빌린 커넥션을 필드(참조)로 들고 있어서, 풀에는 "사용 중"으로 표시되고 다른 쪽이 쓸 수 없는 상태를 말한다. 스레드는 코드를 실행하는 일꾼이고, 무엇을 담아 두는 칸은 객체에 있다. 커넥션을 담고 있는 객체가 EntityManager(하이버네이트 Session 안의 논리 커넥션)다.

```
스레드 A ─ ThreadLocal(스레드 전용 사물함) ─ EntityManager ─ 커넥션 2
스레드 B ─ ThreadLocal                    ─ EntityManager ─ 커넥션 4
                                              커넥션 풀: 1, 3, 5는 쉬는 중
```

스프링은 트랜잭션을 열 때 EntityManager를 현재 스레드의 ThreadLocal에 넣어 둔다(`TransactionSynchronizationManager`). 그래서 같은 스레드에서 실행되는 서비스·리포지토리 코드는 모두 같은 EntityManager, 곧 같은 커넥션을 쓴다. "스레드가 잡는다"는 말은 이 연결을 줄여 말한 것으로 볼 수 있다.

그래도 주인을 EntityManager로 보는 것이 정확한 이유
- 스프링 없이 한 스레드가 EntityManager를 두 개 만들면 커넥션도 두 개를 쥔다.
- `REQUIRES_NEW`도 같은 스레드에서 EntityManager를 하나 더 만들어 커넥션을 하나 더 쥐는 경우다.
- EntityManager를 다른 스레드로 넘기면 커넥션도 따라간다(스레드 안전하지 않아 하면 안 되지만).
즉 커넥션은 EntityManager를 따라다니고, 스프링에서는 EntityManager가 스레드에 1:1로 붙어 있어 스레드가 잡는 것처럼 보인다.

## 추가 질문: 여기서 말하는 스레드는 OS 스레드인가, 자바 스레드인가
자바 스레드(`java.lang.Thread` 객체)다. ThreadLocal은 이 자바 스레드 객체 안에 있는 칸(`threadLocals` 필드)이라서, 자바 스레드 단위로 따로 갖는다. OS는 ThreadLocal을 모른다.

다만 보통의 자바 스레드(플랫폼 스레드)는 OS 스레드 하나에 1:1로 붙어 있다. 그래서 톰캣 요청 스레드처럼 평소 쓰는 스레드라면 "자바 스레드 하나 = OS 스레드 하나"라 둘을 구분할 일이 거의 없다.

```
플랫폼 스레드:  자바 스레드 1 ── OS 스레드 1   (1:1, 기본값)
가상 스레드:    자바 스레드 수천 개 ── OS 스레드 몇 개 위를 번갈아 탄다
```

둘이 갈라지는 경우는 가상 스레드(자바 21부터)다. 가상 스레드는 OS 스레드(캐리어 스레드) 위에 잠깐 올라탔다가, I/O를 기다릴 때 내려오고 나중에 다른 OS 스레드에 다시 올라탈 수 있다. 이때도 ThreadLocal과 EntityManager, 커넥션은 가상 스레드(자바 스레드)를 따라간다. OS 스레드가 바뀌어도 트랜잭션은 그대로 이어진다. 그래서 "스레드가 커넥션을 잡는다"고 할 때의 스레드는 자바 스레드로 이해하면 된다.

이 프로젝트에서는 `assistant-service`와 `mock-pg`만 `spring.threads.virtual.enabled: true`로 가상 스레드를 쓴다. JPA를 쓰는 예매·결제·사용자 서비스는 기본값인 플랫폼 스레드(톰캣 스레드 풀)다.

## 추가 질문: 요청 하나가 커넥션을 여러 개 쥐는 경우
반대 방향은 있다. 요청(스레드) 하나가 커넥션을 여러 개 쥘 수 있다. `REQUIRES_NEW`로 새 트랜잭션을 열면 바깥 트랜잭션을 잠시 멈추고 새 EntityManager와 새 커넥션을 쓴다. 이때 바깥 커넥션은 돌려주지 않고 들고 있다.
```
요청 1개
 ├─ 바깥 트랜잭션: EntityManager A + 커넥션 1 (멈춤, 계속 쥠)
 └─ REQUIRES_NEW : EntityManager B + 커넥션 2
```
주의: 커넥션 풀이 10개인데 동시에 10개 요청이 바깥 커넥션을 쥔 채 `REQUIRES_NEW`로 하나씩 더 달라고 하면, 아무도 받지 못하고 서로 기다리다 시간 초과가 난다(커넥션 풀 고갈 교착).

이 프로젝트에서는 `payment-service`의 `OpsRunner`가 `PROPAGATION_REQUIRES_NEW`인 `TransactionTemplate`(`separateTransaction`)을 둔다. 수동 운영 작업이 거부되면 적용 트랜잭션이 롤백된 뒤, 거부(REJECTED) 감사 기록을 이 별도 트랜잭션으로 남긴다. 롤백에 휩쓸려 기록까지 사라지지 않게 하려는 것이다.

## 이 프로젝트에서는
- 대부분은 Spring Data 리포지토리를 쓰고, 좌석 선점은 `JpaSeatHoldInventoryRepository`가 `EntityManager`를 직접 주입받아 쓴다. `em.createQuery(...)`로 JPQL 조회를 하고, `em.createNativeQuery("SELECT set_config('lock_timeout', ...)")`로 이 트랜잭션의 잠금 대기 시간을 정한다. 리포지토리 메서드 이름으로 표현하기 어려운 쿼리를 한 클래스에 모으려는 선택이다.

## 면접 포인트
- "EntityManager와 EntityManagerFactory의 차이는?" → 팩토리는 앱에 하나, 비싸고 스레드 안전. EntityManager는 트랜잭션(요청)마다 하나, 스레드 간 공유 금지.
- "스프링에서 EntityManager 필드를 싱글톤 빈에 둬도 되는 이유는?" → 주입되는 것이 공유 프록시이고, 호출 때마다 현재 트랜잭션의 EntityManager로 위임하기 때문.

## 참고
- Jakarta Persistence 명세 "EntityManager", "Persistence Context"
- Spring Framework 문서 "JPA - Implementing DAOs Based on JPA: EntityManagerFactory and EntityManager"
