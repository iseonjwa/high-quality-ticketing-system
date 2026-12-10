---
title: JPA 이전에는 조회 결과로 객체를 직접 조립해야 했나, MyBatis와 JdbcTemplate에서도 그랬나
date: 2026-12-07
updated: 2026-12-08
asker: kye
level: 중급
tags: [jpa, mybatis, jdbctemplate, jdbc, orm, paradigm-mismatch]
---

# JPA 이전에는 조회 결과로 객체를 직접 조립해야 했나, MyBatis와 JdbcTemplate에서도 그랬나

## 질문
객체와 테이블의 패러다임 불일치 때문에 과거에는 객체를 테이블에 맞춰 모델링했다(`Member`가 `Team` 대신 `teamId`를 필드로 가짐). 또 `MEMBER JOIN TEAM`을 실행한 뒤 `new Member()`, `new Team()`을 만들고 값을 채워 `member.setTeam(team)`으로 직접 연결했다. 이런 방식은 언제까지 쓰였나. MyBatis나 JdbcTemplate에서도 이렇게 짜야 했나.

## 짧은 답
- 이 방식은 시대가 끝난 것이 아니라 "SQL 중심으로 개발하면 지금도 생기는 일"이다. JPA가 나온 뒤에도(JPA 1.0은 2006년) 국내에서는 MyBatis·iBATIS가 2010년대 중반까지 주류였고 지금도 많이 쓴다.
- 순수 JDBC: 예시 코드 그대로다. `ResultSet`에서 컬럼을 하나씩 꺼내 `new`로 객체를 만들고 연결까지 손으로 한다.
- JdbcTemplate: 커넥션·예외 처리 같은 반복 코드는 없어지지만, `RowMapper` 안에서 `new Member()`, `new Team()`, `setTeam()`을 하는 것은 여전히 개발자 몫이다.
- MyBatis: `resultMap`의 `association`·`collection`으로 조인 결과를 `Member` 안의 `Team`으로 매핑하는 것을 XML로 선언할 수 있다. 조립 코드는 사라지지만 SQL과 매핑 규칙은 직접 쓴다.
- 세 방식 모두 남는 근본 문제는 "어떤 SQL을 실행했느냐가 객체 그래프의 범위를 정한다"는 것이다. JPA가 해결한 핵심은 조립 코드보다 이 부분이다.

## 자세히

### 1. 순수 JDBC (1997년 JDBC 1.0~)
```java
ResultSet rs = pstmt.executeQuery();
if (rs.next()) {
    Member member = new Member();
    member.setId(rs.getString("MEMBER_ID"));
    member.setUsername(rs.getString("USERNAME"));
    Team team = new Team();
    team.setId(rs.getLong("TEAM_ID"));
    team.setName(rs.getString("TEAM_NAME"));
    member.setTeam(team);
}
```
커넥션 얻기, `PreparedStatement`, `try/finally`로 자원 닫기, `SQLException` 처리까지 모두 직접 한다. 질문의 예시 코드가 이 단계다.

### 2. JdbcTemplate (Spring 1.0, 2004년~)
```java
Member member = jdbcTemplate.queryForObject(
    "SELECT M.*, T.NAME AS TEAM_NAME FROM MEMBER M JOIN TEAM T ON M.TEAM_ID = T.TEAM_ID WHERE M.MEMBER_ID = ?",
    (rs, rowNum) -> {
        Team team = new Team(rs.getLong("TEAM_ID"), rs.getString("TEAM_NAME"));
        Member m = new Member(rs.getString("MEMBER_ID"), rs.getString("USERNAME"));
        m.setTeam(team);
        return m;
    },
    memberId);
```
JdbcTemplate이 없애 준 것은 JDBC의 반복 코드(커넥션, 자원 정리, 예외 변환)다. 결과를 객체로 바꾸고 관계를 잇는 일은 `RowMapper`로 자리만 옮겼을 뿐 그대로 남는다. `BeanPropertyRowMapper`는 컬럼과 필드 이름이 같으면 자동으로 채워 주지만 평평한 객체 하나까지만이고, 중첩 객체(`member.team`)는 못 만든다. 1:N(팀 하나에 회원 여러 명)을 조인으로 읽으면 행이 여러 개라 `ResultSetExtractor`로 같은 팀을 묶는 코드도 직접 써야 한다.

### 3. MyBatis (iBATIS 2002년~, 2010년 MyBatis로 이름 변경)
```xml
<resultMap id="memberWithTeam" type="Member">
  <id property="id" column="MEMBER_ID"/>
  <result property="username" column="USERNAME"/>
  <association property="team" javaType="Team">
    <id property="id" column="TEAM_ID"/>
    <result property="name" column="TEAM_NAME"/>
  </association>
</resultMap>

<select id="findWithTeam" resultMap="memberWithTeam">
  SELECT M.MEMBER_ID, M.USERNAME, T.TEAM_ID, T.NAME AS TEAM_NAME
  FROM MEMBER M JOIN TEAM T ON M.TEAM_ID = T.TEAM_ID
  WHERE M.MEMBER_ID = #{id}
</select>
```
`new`와 `setTeam()`을 MyBatis가 대신 해 준다. `collection`으로 1:N도 묶어 주고, 중첩 select와 `lazyLoadingEnabled`로 지연 로딩도 흉내 낼 수 있다. 그래서 MyBatis를 쓰면 `Member`가 `Team`을 필드로 갖는 객체 모델이 충분히 가능하다. 다만 SQL과 매핑 규칙을 SQL마다 직접 쓰고, 테이블 컬럼이 바뀌면 SQL과 `resultMap`을 모두 고친다.

### 4. "teamId를 필드로 갖는 모델링"은 도구가 강제한 것인가
강제는 아니다. 어떤 방식에서도 `Team team` 필드를 둘 수 있다. 그런데 SQL 중심으로 개발하면 테이블 모양을 따르는 쪽이 편해서 그렇게 되기 쉬웠다.
- 저장할 때 INSERT에는 `TEAM_ID` 값이 필요하다. `teamId` 필드면 바로 넣고, `Team` 필드면 `member.getTeam().getId()`로 꺼내야 한다.
- 조회할 때 `Team` 필드를 두면 조인 SQL과 조립(또는 `resultMap`)을 따로 써야 한다. `teamId`만 두면 `MEMBER`만 읽으면 된다.
- 결과적으로 객체는 데이터를 옮기는 그릇(DTO에 가까운 모양)이 되고, 객체끼리 참조를 따라가는 대신 id로 다시 조회하는 코드가 늘었다.

### 5. 세 방식 모두에 남는 근본 문제
1. 엔티티를 믿을 수 없다: `memberDao.find(id)`가 반환한 `member.getTeam()`이 채워져 있는지는 DAO 안의 SQL을 열어 봐야 안다. `find()`, `findWithTeam()`, `findWithTeamAndOrders()`처럼 조회 범위마다 메서드가 늘어난다. 계층을 나눠도 서비스가 DAO의 SQL에 묶이는 것이다(논리적으로는 계층 분할이 안 된다).
2. 같은 행을 두 번 조회하면 서로 다른 객체가 나온다(`find(id) != find(id)`). 같은 트랜잭션 안에서 한 객체를 고쳐도 다른 객체에는 반영되지 않는다.
3. 수정 SQL도 직접 쓴다: 객체 필드를 바꿔도 UPDATE SQL을 짜서 호출해야 DB에 반영된다.

JPA는 이것을 영속성 컨텍스트와 연관관계 매핑으로 푼다. 같은 id는 같은 객체를 돌려주고(1차 캐시, 동일성 보장), `member.getTeam()`은 필요할 때 프록시로 조회하며(지연 로딩), 필드를 바꾸면 커밋 때 UPDATE를 만든다(변경 감지). 대가로 실행되는 SQL이 코드에 보이지 않아 N+1 같은 문제를 따로 신경 써야 한다.

### 6. 시기 정리
| 연도 | 일 |
|---|---|
| 1997 | JDBC 1.0. 모든 매핑을 손으로 |
| 1999~ | EJB 엔티티 빈(CMP). 초기 ORM 시도였지만 무겁고 불편해 잘 쓰이지 않았다 |
| 2001 | Hibernate 등장 |
| 2002 | iBATIS 등장. SQL을 XML로 분리하고 결과 매핑을 선언 |
| 2004 | Spring 1.0과 JdbcTemplate |
| 2006 | JPA 1.0(Java EE 5). Hibernate 개발자가 표준 설계에 참여 |
| 2010 | iBATIS가 MyBatis로 이름을 바꿈 |
| 2010년대 중반~ | 국내 서비스 회사에서 JPA가 주류로 넘어감. SI·공공(전자정부 프레임워크)은 MyBatis 비중이 여전히 크다 |

지금도 복잡한 통계 조회는 MyBatis나 네이티브 SQL, 대량 배치 INSERT는 JdbcTemplate을 JPA와 함께 쓰는 경우가 많다. "언제까지"보다 "SQL을 직접 쓰는 방식을 고르면 이 비용을 낸다"로 이해하는 것이 정확하다.

## 추가 질문: MyBatis에서 `member.getTeam()`은 언제 채워지고 언제 안 채워지나
MyBatis의 매핑은 클래스가 아니라 SQL 문(`<select id>`)마다 정해진다. 같은 `Member` 타입이라도 어느 select가 만들었느냐에 따라 `team`이 채워지기도 하고 비기도 한다. 반면 JPA는 매핑을 엔티티 클래스에 한 번 정의하므로 어떤 쿼리로 가져와도 `getTeam()`이 동작한다(안 읽었으면 프록시가 그때 조회).

채워지는 경우
1. 조인 + 중첩 결과 매핑: SQL이 팀 컬럼까지 SELECT하고, `resultMap`에 `<association property="team">`이 있다(위 `findWithTeam` 예). 쿼리 한 번에 채워진다.
2. 중첩 select: `<association property="team" column="TEAM_ID" select="findTeamById"/>`. 회원을 읽은 뒤 `TEAM_ID`로 팀 조회 SQL을 한 번 더 실행해 채운다. 회원 목록을 읽으면 회원 수만큼 팀 조회가 나가는 N+1이 생긴다. `fetchType="lazy"`(또는 전역 `lazyLoadingEnabled=true`)를 주면 `Member` 대신 프록시가 돌아오고, `getTeam()`을 부르는 순간 조회한다.
3. 자동 매핑 + 점 표기 별칭: `resultType="Member"`여도 `T.NAME AS "team.name"`처럼 별칭을 주면 중첩 속성에 넣어 준다.

안 채워지는 경우(`null`)
1. `resultType="Member"` 또는 `association`이 없는 `resultMap`으로 회원 컬럼만 매핑할 때. `TEAM_ID` 컬럼이 있어도 `team` 객체를 만들지 않는다.
2. `resultMap`에는 `association`이 있는데 SQL이 팀 컬럼을 SELECT하지 않을 때(조인을 빼먹었거나 `SELECT M.*`만 한 경우). 매핑할 값이 하나도 없으면 MyBatis는 `team`을 `null`로 둔다. 오류 없이 조용히 비어서 찾기 어렵다.
3. LEFT JOIN으로 팀이 없는 회원을 읽을 때. 이것은 데이터가 실제로 없어서 `null`인 정상 결과다.

```java
interface MemberMapper {
    Member findById(String id);         // resultType="Member" → team == null
    Member findWithTeam(String id);     // 조인 + association → team 채워짐
    List<Member> findAll();             // 무엇으로 매핑했는지 XML을 열어 봐야 안다
}
```
그래서 "MyBatis가 조립해 준다"는 말은 "그 SQL에 맞춰 조립 규칙을 써 두면 대신 실행해 준다"는 뜻이다. 서비스 코드에서 `member.getTeam()`을 믿으려면 어떤 매퍼 메서드로 가져왔는지와 그 XML을 알아야 하고, 이것이 앞의 "엔티티를 믿을 수 없다"의 실제 모습이다.

덧붙여, 1:N을 조인으로 읽을 때(`<collection>`)는 `<id>`를 지정해야 MyBatis가 같은 회원 행들을 하나로 묶는다. 빠뜨리면 모든 컬럼을 비교해 묶기 때문에 느리거나 묶음이 틀어질 수 있다.

## 추가 질문: JPA는 매핑을 클래스에 한 번만 적는다는 것은 무슨 뜻이고, MyBatis와 어떻게 다른가
연결 정보(회원과 팀이 `TEAM_ID`로 이어진다)를 어디에 적느냐가 다르다.

JPA: 엔티티 클래스 필드에 한 번 적는다.
```java
@Entity
class Member {
    @Id String id;
    String username;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "TEAM_ID")   // 회원의 TEAM_ID 컬럼이 팀을 가리킨다
    Team team;
}
```
이후 어떤 방법으로 `Member`를 가져와도 하이버네이트는 이 정보를 안다.
- `em.find(Member.class, "a")`, `select m from Member m` 처럼 팀을 조인하지 않아도, 회원 행의 `TEAM_ID`로 팀 프록시를 넣어 둔다.
- `member.getTeam().getName()`을 부르는 순간 `select ... from team where team_id = ?`를 실행한다.
- `join fetch m.team`으로 가져오면 처음부터 진짜 팀이 들어 있다.
쿼리는 "언제 읽느냐"만 바꾸고, "팀이 있느냐"는 바꾸지 못한다. 그래서 `getTeam()`은 `null`이 아니다(실제로 팀이 없는 회원만 `null`).

MyBatis: `Member` 클래스는 평범한 자바 클래스이고 DB를 모른다. 연결 정보는 XML의 `resultMap`에 있고, 그 `resultMap`은 그것을 쓰는 `<select>`에만 적용된다. `<select>`가 다섯 개면 연결 정보를 다섯 번 챙겨야 하고, 하나라도 빠뜨리면 그 select로 가져온 회원은 팀이 `null`이다.

| | JPA | MyBatis |
|---|---|---|
| 연결 정보 위치 | 엔티티 클래스(`@ManyToOne`) | 매퍼 XML(`resultMap`) |
| 적용 범위 | 그 클래스를 가져오는 모든 조회 | 그 `resultMap`을 쓰는 select만 |
| 안 읽은 연관 객체 | 프록시가 있다가 필요할 때 조회 | `null` |

비유: JPA는 부품 자체에 "이 구멍에 팀 부품이 끼워진다"는 표시가 새겨져 있어서, 누가 조립하든 나중에라도 팀 부품을 찾아 끼운다. MyBatis는 부품에 표시가 없고 조립 설명서(select마다)에만 적혀 있어서, 설명서에 빠지면 그 칸은 빈다.

## 추가 질문: MyBatis의 `resultMap`은 어떻게 쓰나
`resultMap`은 "SQL 결과의 어느 컬럼을 객체의 어느 필드에 넣을지" 적은 표다. 매퍼 XML 하나는 보통 자바 매퍼 인터페이스 하나와 짝을 이룬다.

```java
public interface MemberMapper {
    Member findWithTeam(String id);
    List<Member> findAllWithTeam();
}
```

```xml
<mapper namespace="com.example.MemberMapper">   <!-- 짝이 되는 인터페이스 -->

  <!-- 1. 결과 → 객체 규칙 -->
  <resultMap id="memberWithTeam" type="Member">
    <id     property="id"       column="MEMBER_ID"/>   <!-- 식별자(같은 회원 묶기에 쓰임) -->
    <result property="username" column="USERNAME"/>    <!-- 일반 필드 -->
    <association property="team" javaType="Team">      <!-- 객체 하나(N:1) -->
      <id     property="id"   column="TEAM_ID"/>
      <result property="name" column="TEAM_NAME"/>
    </association>
  </resultMap>

  <!-- 2. SQL에서 그 규칙을 이름으로 가져다 쓴다 -->
  <select id="findWithTeam" resultMap="memberWithTeam">
    SELECT M.MEMBER_ID, M.USERNAME, T.TEAM_ID, T.NAME AS TEAM_NAME
    FROM MEMBER M JOIN TEAM T ON M.TEAM_ID = T.TEAM_ID
    WHERE M.MEMBER_ID = #{id}
  </select>

  <select id="findAllWithTeam" resultMap="memberWithTeam">
    SELECT M.MEMBER_ID, M.USERNAME, T.TEAM_ID, T.NAME AS TEAM_NAME
    FROM MEMBER M JOIN TEAM T ON M.TEAM_ID = T.TEAM_ID
  </select>
</mapper>
```

읽는 법
- `<select id>`는 인터페이스의 메서드 이름과 같다. `memberMapper.findWithTeam("a")`를 부르면 이 SQL이 실행된다.
- `resultMap="memberWithTeam"`이 "결과를 이 규칙으로 객체로 만들라"는 뜻이다.
- `column`은 SQL 결과의 컬럼 이름(별칭 포함), `property`는 자바 필드 이름이다.
- 팀 하나에 회원 여러 명처럼 목록이면 `association` 대신 `<collection property="members" ofType="Member">`를 쓴다.

`resultMap`은 여러 select가 함께 쓸 수 있으므로 규칙 자체를 매번 다시 적지는 않는다. 다만 각 select가 그 `resultMap`을 지정하고 팀 컬럼을 같은 별칭으로 SELECT해야 한다. 둘 중 하나를 빠뜨리면 그 select에서는 팀이 `null`이다.

## 추가 질문: MyBatis 매퍼 파일에 쓰는 것은 SQL인가, JPQL인가
SQL이다. 정확히는 그 DB가 이해하는 네이티브 SQL(PostgreSQL이면 PostgreSQL 문법)이고, MyBatis는 이것을 고치지 않고 거의 그대로 JDBC로 보낸다. MyBatis가 하는 일은 SQL 앞뒤뿐이다.
- 앞: `#{id}`를 `?`로 바꿔 `PreparedStatement`에 값을 바인딩하고, `<if>`·`<foreach>` 같은 동적 SQL 태그로 문장을 조립한다.
- 뒤: 결과 `ResultSet`을 `resultType`·`resultMap` 규칙대로 객체에 넣는다.

JPQL은 JPA의 쿼리 언어라 MyBatis에는 없다. 둘의 차이는 무엇을 대상으로 쓰느냐다.

| | MyBatis SQL | JPQL |
|---|---|---|
| 대상 | 테이블과 컬럼 | 엔티티와 필드 |
| 예 | `SELECT M.*, T.NAME FROM MEMBER M JOIN TEAM T ON M.TEAM_ID = T.TEAM_ID` | `select m from Member m join fetch m.team` |
| 조인 조건 | `ON`으로 직접 쓴다 | 연관 필드(`m.team`)로 따라가면 JPA가 매핑에서 조건을 만든다 |
| DB 의존 | 해당 DB 문법에 묶인다(`LIMIT`, `ROWNUM` 등) | JPA 구현체가 DB 방언(Dialect)에 맞는 SQL로 번역한다 |
| 결과 | 행 → `resultMap`으로 객체 조립 | 영속성 컨텍스트가 관리하는 엔티티 |

그래서 MyBatis는 "SQL 매퍼", JPA는 "ORM"으로 부른다. MyBatis는 SQL을 개발자가 쓰고 결과 매핑만 돕고, JPA는 객체 기준으로 쓰면 SQL을 만들어 준다. JPA에서도 `@Query(nativeQuery = true)`나 `createNativeQuery`로 네이티브 SQL을 쓸 수 있다.

## 추가 질문(2026-12-08): MyBatis SQL은 DB마다 방언을 지켜 써야 하나
그렇다. MyBatis는 SQL을 고치지 않고 그대로 보내므로, 받는 DB가 이해하는 문법으로 써야 한다. 다만 표준 SQL 부분(`SELECT`, `JOIN`, `WHERE`, `GROUP BY`)은 대부분의 DB에서 같아서, 달라지는 곳은 일부다.

| 기능 | PostgreSQL | MySQL | Oracle(옛 방식) |
|---|---|---|---|
| 페이징 | `LIMIT 10 OFFSET 20` | `LIMIT 20, 10` | `ROWNUM` 감싸기 |
| 새 ID | `nextval('seq')`, `RETURNING id` | `AUTO_INCREMENT` | `seq.NEXTVAL` |
| 문자열 잇기 | `a \|\| b` | `CONCAT(a, b)` | `a \|\| b` |
| 있으면 수정, 없으면 넣기 | `ON CONFLICT ... DO UPDATE` | `ON DUPLICATE KEY UPDATE` | `MERGE` |

그래서 DB를 바꾸면 이런 SQL을 찾아 다시 써야 한다. MyBatis도 대비책은 있다. `databaseIdProvider`를 설정하고 `<select id="find" databaseId="postgresql">`처럼 DB별로 SQL을 따로 둘 수 있고, 페이징은 PageHelper 같은 플러그인이 DB에 맞게 붙여 준다. 그래도 SQL을 DB별로 직접 쓰는 일은 남는다.

JPA는 JPQL을 하이버네이트의 방언(Dialect) 클래스가 DB에 맞는 SQL로 번역하므로, 대부분 쿼리를 고치지 않고 DB를 바꿀 수 있다. 네이티브 SQL을 쓴 부분은 JPA에서도 MyBatis와 같이 DB에 묶인다(이 프로젝트의 `FOR UPDATE SKIP LOCKED` 네이티브 쿼리처럼).

## 추가 질문: SQL과 쿼리는 어떻게 다르고, JPA에서 객체 기준으로 쿼리를 쓴다는 것은 무엇을 쓰는가
쿼리(query)는 "이 조건의 데이터를 달라"는 질의(요청) 자체를 가리키는 일반 명사다. SQL은 그 질의를 관계형 DB에 쓰는 언어 중 하나다. 쿼리를 적는 언어는 여러 가지다.

| 쿼리 언어 | 누구에게 묻나 | 예 |
|---|---|---|
| SQL | 관계형 DB(PostgreSQL, MySQL) | `SELECT * FROM schedule WHERE id = 1` |
| JPQL | JPA(엔티티 모델). 결국 SQL로 번역된다 | `select s from Schedule s where s.id = 1` |
| MongoDB 쿼리 | MongoDB | `db.schedule.find({ _id: 1 })` |
| GraphQL | GraphQL API 서버 | `{ schedule(id: 1) { startsAt } }` |

그래서 "SQL을 쓴다"는 언어까지 정한 말이고, "쿼리를 쓴다"는 언어는 정하지 않은 말이다. 앞의 "JPA는 객체 기준으로 쿼리를 쓰면 SQL을 만들어 준다"는 "개발자는 JPQL이나 메서드 이름으로 묻고, DB에 보내는 SQL은 JPA(하이버네이트)가 만든다"는 뜻이다.

JPA에서 개발자가 실제로 쓰는 것은 네 가지다. 어느 것이든 테이블·컬럼 이름이 아니라 엔티티 클래스·필드 이름으로 쓴다.

1. 쿼리 없이 메서드 호출: `em.find(Schedule.class, id)`, Spring Data의 `findById(id)`. 하이버네이트가 `select ... from schedule where id=?`를 만든다.
2. 메서드 이름으로 만드는 쿼리(Spring Data): `findByReservationId(Long reservationId)`라고 이름만 지으면 Spring Data가 이름을 해석해 `where p.reservationId = ?1`인 JPQL을 만든다(`payment-service`의 `PaymentRepository`).
3. JPQL 문자열: `@Query`에 직접 쓴다. 이 프로젝트의 `SpringDataScheduleRepository` 예
   ```java
   @Query("select s from Schedule s join fetch s.venue where s.concert.id = :concertId order by s.startsAt asc")
   ```
   - `Schedule`은 테이블이 아니라 엔티티 클래스 이름이다.
   - `s.venue`, `s.concert.id`는 필드를 따라가는 경로다. `ON` 조건이나 `concert_id` 컬럼 이름을 쓰지 않아도 하이버네이트가 `@ManyToOne` 매핑을 보고 조인과 조건을 만든다.
   - `select s`는 컬럼 목록이 아니라 "Schedule 엔티티를 달라"는 뜻이고, 결과는 영속성 컨텍스트가 관리하는 `Schedule` 객체다.
4. 자바 코드로 JPQL 조립: Criteria API(JPA 표준)나 QueryDSL. 문자열 대신 메서드 체인으로 써서 오타를 컴파일 때 잡는다. 이 프로젝트에서는 쓰지 않는다.

같은 질의를 SQL로 쓰면 개발자가 테이블 구조를 직접 다룬다.
```sql
SELECT s.*, v.*
FROM schedule s
JOIN venue v ON v.id = s.venue_id
WHERE s.concert_id = ?
ORDER BY s.starts_at ASC
```
테이블·컬럼 이름이 바뀌면 SQL은 고쳐야 하지만, JPQL은 엔티티의 매핑(`@Table`, `@Column`, `@JoinColumn`)만 고치면 된다. 반대로 DB 고유 기능(PostgreSQL 전용 함수 등)이 필요하면 `@Query(nativeQuery = true)`로 SQL을 직접 쓴다(`payment-service`의 `SpringDataBillingKeyRepository`).

## 추가 질문: JPA는 관계형 DB에만 적용되나
표준의 목적은 관계형 DB다. JPA(지금 이름은 Jakarta Persistence)는 객체-관계 매핑(ORM) 표준으로 정의되어 있고, 구현체(하이버네이트 등)는 JDBC로 SQL을 보낸다. `@Table`, `@Column`, `@JoinColumn`, 트랜잭션, JPQL의 조인이 모두 테이블·외래 키·SQL을 전제로 한다.

NoSQL에 JPA API를 씌우려는 시도는 있었다.
- Hibernate OGM: MongoDB·Neo4j·Infinispan에 JPA API를 제공했지만 지금은 개발이 멈췄다.
- EclipseLink NoSQL, DataNucleus: 일부 NoSQL 저장소를 JPA 방식으로 지원한다.
널리 쓰이지 않은 이유는 모델이 맞지 않아서다. 문서형 DB에는 조인·외래 키가 없거나 약하고, 여러 문서에 걸친 트랜잭션이 제한적이며, JPQL로 표현하기 어려운 고유 질의(중첩 문서 검색, 그래프 탐색)가 많다. 맞지 않는 추상화를 씌우면 각 저장소의 장점을 못 쓴다.

실무에서 NoSQL은 저장소마다 전용 도구를 쓴다. 스프링에서는 Spring Data 계열이 저장소별 모듈을 둔다.

| 저장소 | 스프링 모듈 | JPA인가 |
|---|---|---|
| PostgreSQL, MySQL | Spring Data JPA(내부에서 하이버네이트) | 그렇다 |
| MongoDB | Spring Data MongoDB(`@Document`, `MongoTemplate`) | 아니다 |
| Redis | Spring Data Redis(`RedisTemplate`, `@RedisHash`) | 아니다 |
| Elasticsearch | Spring Data Elasticsearch | 아니다 |

헷갈리기 쉬운 점: Spring Data 모듈들은 `CrudRepository`, `findByXxx` 메서드 이름 쿼리 같은 리포지토리 방식을 공통으로 제공해서 겉모습이 JPA와 비슷하다. 하지만 이것은 Spring Data의 공통 추상화이고, 영속성 컨텍스트·변경 감지·지연 로딩 같은 JPA 기능은 Spring Data JPA에만 있다. 최근에는 Jakarta NoSQL, Jakarta Data처럼 NoSQL과 리포지토리를 위한 별도 표준이 따로 만들어지고 있다.

## 추가 질문(2026-12-08): JPA는 자바에서만 쓰이나
JPA는 자바 진영의 표준(지금 이름 Jakarta Persistence)이라 자바용이다. 다만 JVM 위에서 도는 언어는 같이 쓸 수 있다. 코틀린 스프링 프로젝트가 JPA를 많이 쓰고, 엔티티에 필요한 기본 생성자·`open` 클래스를 맞추려고 `kotlin-jpa`(no-arg), `allopen` 플러그인을 붙인다.

객체와 테이블을 이어 주는 ORM이라는 생각 자체는 언어마다 있고, 각자 자기 도구가 있다.

| 언어 | 대표 ORM |
|---|---|
| 자바·코틀린 | JPA(하이버네이트) |
| C# | Entity Framework |
| 파이썬 | SQLAlchemy, Django ORM |
| 자바스크립트·타입스크립트 | Prisma, TypeORM |
| 루비 | Active Record(Rails) |
| Go | GORM |

영속성 컨텍스트, 변경 감지, 지연 로딩, N+1 같은 개념은 이름만 조금 다를 뿐 이들 대부분에 비슷하게 있다.

## 이 프로젝트에서는
- 예매 서비스의 `Schedule` 같은 엔티티는 JPA `@ManyToOne(fetch = LAZY)`로 연관 객체를 필드로 갖는다(`docs/learning/youngeun/qna/2026-12-02-what-is-framework.md`의 프록시 표 참고). 객체를 조립하는 코드가 없다.
- 반대로 대기열은 DB가 아니라 Redis Lua로 처리해서 결과를 직접 해석해 값으로 바꾼다. ORM이 해 주는 일이 없는 영역은 매핑을 손으로 한다는 점에서 JDBC 시절과 같은 구조다.

## 면접 포인트
- "MyBatis를 쓰면 객체를 테이블에 맞춰 모델링해야 하나?" → 아니다. `resultMap`의 `association`·`collection`으로 객체 그래프를 매핑할 수 있다. 다만 SQL마다 조회 범위가 달라 엔티티 그래프를 믿을 수 없고, 동일성 보장·변경 감지가 없다.
- "JdbcTemplate과 JPA의 차이는?" → JdbcTemplate은 JDBC 반복 코드를 줄인 SQL 매퍼 도구이고 매핑은 `RowMapper`로 직접 한다. JPA는 객체를 저장·조회하면 SQL을 만들어 주고 영속성 컨텍스트로 동일성, 지연 로딩, 변경 감지를 제공한다.
- "패러다임 불일치의 진짜 비용은?" → 반복 코드보다 "실행한 SQL이 객체 탐색 범위를 정한다"는 점. 서비스 계층이 DAO의 SQL을 알아야 해서 계층이 사실상 분리되지 않는다.

## 참고
- 김영한, 『자바 ORM 표준 JPA 프로그래밍』 1장(SQL 중심 개발의 문제와 패러다임 불일치)
- MyBatis 문서 "Mapper XML Files - Result Maps"(association, collection)
- Spring Framework 문서 "Data Access with JDBC"(JdbcTemplate, RowMapper, ResultSetExtractor)
