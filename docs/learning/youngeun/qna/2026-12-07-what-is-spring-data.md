---
title: Spring Data란 무엇인가
date: 2026-12-07
updated: 2026-12-07
asker: kye
level: 기초
tags: [spring-data, jpa, repository]
---

# Spring Data란 무엇인가

## 질문
Spring Data가 정확히 무엇인가. 최대한 쉽게.

## 짧은 답
Spring Data는 "저장소(DB)에서 꺼내고 넣는 코드를 대신 만들어 주는 스프링 도구 모음"이다. 개발자는 인터페이스에 메서드 이름만 적고, 실제 구현은 Spring Data가 만든다.

## 자세히

### 비유
식당에서 주문서에 "김치찌개 1개"라고만 적으면 주방이 알아서 만든다. 개발자는 주문서(인터페이스)만 쓰고, 요리(DB에 보내는 코드)는 Spring Data가 한다.

### 예
```java
interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByReservationId(Long reservationId);
}
```
- 이 인터페이스를 구현하는 클래스를 아무도 쓰지 않았다.
- 그래도 `save`, `findById`, `delete`가 바로 된다(`JpaRepository`가 기본으로 준다).
- `findByReservationId`는 이름을 보고 "reservationId로 찾기"라고 해석해 쿼리를 만든다.
- 실제 객체는 스프링이 실행 중에 만든 프록시다.

### 이름 때문에 헷갈리는 점
Spring Data는 하나가 아니라 저장소별 모듈 묶음이다.
- Spring Data JPA: 관계형 DB용. 안에서 JPA(하이버네이트)를 쓴다.
- Spring Data Redis, Spring Data MongoDB 등: 각 저장소용. JPA와 상관없다.

모듈마다 "리포지토리 인터페이스 + 메서드 이름 쿼리"라는 사용법이 같아서 저장소가 바뀌어도 쓰는 모양이 비슷하다.

### JPA와의 관계
- JPA: 객체를 관계형 DB에 저장하는 표준. 하이버네이트가 실제로 일한다.
- Spring Data JPA: 그 JPA를 더 편하게 쓰게 해 주는 층. 반복되는 `em.find`, `em.persist`, JPQL 작성을 줄여 준다.

순서로 보면 내 코드 → Spring Data JPA → JPA(하이버네이트) → JDBC → DB.

## 이 프로젝트에서는
- `reservation-service`의 `SpringDataScheduleRepository`, `payment-service`의 `SpringDataBillingKeyRepository`가 Spring Data JPA 리포지토리다.
- 이름에 `SpringData`를 붙여 인프라 계층에 두고, 도메인에는 우리가 정의한 리포지토리 인터페이스(`PaymentRepository` 등)를 둔 뒤 `JpaPaymentRepository`가 둘을 이어 준다.
- 대기열은 Spring Data Redis를 쓰되, 리포지토리 방식이 아니라 같은 모듈의 템플릿 방식(`StringRedisTemplate`)과 Lua 스크립트로 다룬다(`RedisQueueRepository`).

## 추가 질문: 대기열은 왜 Spring Data Redis 리포지토리가 아니라 `StringRedisTemplate`을 쓰나
먼저 바로잡을 점: `StringRedisTemplate`도 Spring Data Redis에 들어 있다(`org.springframework.data.redis.core`). Spring Data Redis는 쓰는 방법이 두 가지다.
- 리포지토리 방식: `@RedisHash` 객체 + `CrudRepository`. 객체를 통째로 저장하고 꺼낸다.
- 템플릿 방식: `RedisTemplate`·`StringRedisTemplate`. Redis 명령을 거의 그대로 부른다.

대기열은 템플릿 방식을 골랐다. 이유는 대기열이 "객체 저장"이 아니라 "줄 세우기"이기 때문이다.
1. 자료구조가 다르다: 리포지토리는 객체를 Hash로 저장한다. 대기열은 도착 순서를 점수로 넣는 Sorted Set(`ZADD`, `ZRANK`)이 필요하다. 리포지토리로는 "내 순번"을 묻는 일을 표현할 수 없다.
2. 여러 명령을 한 번에 해야 한다: 진입·입장·토큰 발급은 "확인하고 → 넣고 → 꺼내기"를 끼어들기 없이 해야 해서 Lua 스크립트로 묶는다(`resources/redis/queue/*.lua`). 스크립트 실행은 `stringRedisTemplate.execute(script, keys, args)`로 한다. 리포지토리 방식에는 이 기능이 없다.
3. 빠르고 단순해야 한다: 리포지토리는 객체를 Hash로 바꾸고 보조 인덱스용 Set까지 관리해서 명령이 더 나간다. 오픈 순간 폭주를 받는 곳이라 필요한 명령만 보낸다.
4. 값이 문자열이다: 사용자 id, 토큰처럼 값이 다 문자열이라 직렬화 설정이 필요 없는 `StringRedisTemplate`이 맞는다.

## 추가 질문: Spring Data Redis 리포지토리 방식은 어떻게 쓰나
로그인 세션을 30분 동안 저장하는 예.

```java
@RedisHash(value = "session", timeToLive = 1800)   // 30분 뒤 자동 삭제
class LoginSession {
    @Id String id;
    @Indexed Long userId;        // 이 필드로 찾으려면 @Indexed
    String nickname;
}

interface LoginSessionRepository extends CrudRepository<LoginSession, String> {
    List<LoginSession> findByUserId(Long userId);
}

sessions.save(new LoginSession("abc", 1L, "영은"));
sessions.findById("abc");
sessions.findByUserId(1L);
```

Redis에 실제로 생기는 키
- `session:abc` (Hash): `userId=1`, `nickname=영은` 같은 필드
- `session` (Set): 저장된 모든 id 목록
- `session:userId:1` (Set): userId가 1인 id 목록. `findByUserId`가 이것을 쓴다

한계: 찾기는 `@Indexed` 필드의 "같다" 조건 정도만 된다. 범위·정렬·순번(`ZRANK`) 질의는 안 되고, 저장 한 번에 보조 Set 갱신까지 명령이 여러 번 나간다. 그래서 세션·캐시처럼 "id로 넣고 꺼내기"에 맞고, 대기열처럼 줄 세우기에는 맞지 않는다.

## 면접 포인트
- "Spring Data JPA와 JPA의 차이는?" → JPA는 표준(구현은 하이버네이트), Spring Data JPA는 그 위에서 리포지토리 구현을 자동으로 만들어 주는 스프링 모듈.
- "인터페이스만 있는데 어떻게 동작하나?" → 스프링이 실행 중에 프록시 구현 객체를 만들어 빈으로 등록한다.

## 참고
- Spring Data 공식 문서(Repositories, Query Methods)
