---
title: 준영속 상태에서 지연 로딩하면 무슨 오류가 나나
date: 2026-12-09
updated: 2026-12-09
asker: kye
level: 기초
tags: [jpa, hibernate, lazy-loading, proxy, detached, lazy-initialization-exception]
---

# 준영속 상태에서 지연 로딩하면 무슨 오류가 나나

## 질문
준영속 상태에서 지연 로딩하면 무슨 오류가 나나.

## 짧은 답
`org.hibernate.LazyInitializationException`이 난다. 지연 로딩할 연관 객체는 아직 내용이 빈 가짜 객체(프록시)인데, 내용을 채우려면 SQL을 보낼 EntityManager(세션)가 있어야 한다. 준영속이면 그 연결이 끊겨 있어서 "세션이 없다(no session)"며 실패한다.

## 자세히

### 실제 메시지 (Hibernate 7.4.13, H2로 실험)
```java
Member m = em.find(Member.class, 1L);   // team은 LAZY라 프록시
em.clear();                             // m은 준영속, team 프록시도 세션과 끊김

m.getTeam().getId();     // 1  (오류 없음)
m.getTeam().getName();   // LazyInitializationException
```

```
단일 연관(@ManyToOne LAZY):
  Could not initialize proxy [...Team#1] - no session
컬렉션(@OneToMany):
  Cannot lazily initialize collection of role '...Team.members' with key '1' (no session)
```

### 왜 나나
프록시는 "택배 송장만 붙은 빈 상자"다. 송장(ID)은 이미 알고 있어서 `getId()`는 상자를 안 열고 답한다. `getName()`처럼 내용물이 필요하면 그때 배달 기사(EntityManager)에게 "가져와 줘"(SELECT)를 시켜야 한다. 준영속이면 기사와 연락이 끊겨 있어서 상자를 채울 수 없다.

### 언제 이렇게 되나
- 트랜잭션이 끝나 EntityManager가 닫힌 뒤(OSIV 끔에서 컨트롤러가 지연 로딩)
- `em.clear()`, `em.detach()` 뒤
- OSIV 켬에서 롤백으로 `clear()`된 뒤

### 피하는 방법
- 트랜잭션 안에서 필요한 연관을 미리 읽는다: `join fetch`, `@EntityGraph`
- 트랜잭션 안에서 DTO로 바꿔서 내보낸다(이 프로젝트 `ConcertDetailReader` 방식)

## 이 프로젝트에서는
OSIV를 꺼 두었으므로(`spring.jpa.open-in-view: false`) 컨트롤러에서 엔티티의 LAZY 연관을 건드리면 이 오류가 난다. 그래서 조회는 트랜잭션 안에서 `join fetch`로 읽고 DTO로 바꿔 내보낸다.

## 면접 포인트
- 프록시의 ID 조회는 초기화 없이 된다. 내용 필드를 읽을 때 초기화된다.
- 오류의 원인은 "준영속"이 아니라 "초기화할 세션이 없음"이다.
