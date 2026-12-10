---
title: persistence.xml은 언제 만들어야 하나
date: 2026-12-08
updated: 2026-12-08
asker: kye
level: 기초
tags: [jpa, persistence-xml, spring-boot, maven, gradle]
---

# persistence.xml은 언제 만들어야 하나

## 질문
Maven에서 JPA를 쓸 때는 `persistence.xml` 파일을 만들어야 하나.

## 짧은 답
Maven이냐 Gradle이냐가 아니라 스프링 부트를 쓰느냐로 갈린다.
- 순수 JPA(스프링 없이 하이버네이트만): `META-INF/persistence.xml`이 필요하다. Maven이든 Gradle이든 같다.
- 스프링 부트: 필요 없다. `application.yml`의 설정으로 스프링 부트가 대신 만든다.

## 자세히

### 순수 JPA
JPA는 시작할 때 "어느 DB에, 어떤 계정으로, 어떤 설정으로 붙을지"를 알아야 한다. 스프링이 없으면 이것을 `persistence.xml`에 적고 이름으로 불러온다.

```xml
<!-- src/main/resources/META-INF/persistence.xml -->
<persistence-unit name="hello">
  <properties>
    <property name="jakarta.persistence.jdbc.url" value="jdbc:h2:tcp://localhost/~/test"/>
    <property name="jakarta.persistence.jdbc.user" value="sa"/>
    <property name="hibernate.show_sql" value="true"/>
  </properties>
</persistence-unit>
```
```java
EntityManagerFactory emf = Persistence.createEntityManagerFactory("hello");
EntityManager em = emf.createEntityManager();
```
JPA 입문 강의에서 Maven 프로젝트에 하이버네이트만 넣고 이 파일을 만드는 것이 이 방식이다. JPA 동작을 스프링 도움 없이 직접 보여 주려는 것이다.

### 스프링 부트
`spring-boot-starter-data-jpa`를 넣으면 스프링 부트가 `application.yml`의 `spring.datasource.*`, `spring.jpa.*` 설정을 읽어 `EntityManagerFactory`를 직접 만든다. 엔티티는 패키지를 훑어서 찾는다. `EntityManager`도 만들어 주입하고 트랜잭션도 관리한다.

비유: 순수 JPA는 가구를 사서 설명서(`persistence.xml`)를 보며 직접 조립하는 것이고, 스프링 부트는 주문서(`application.yml`)만 쓰면 조립까지 해 주는 배송이다.

## 이 프로젝트에서는
Gradle + 스프링 부트라 `persistence.xml`이 없다. DB 접속과 JPA 설정은 각 서비스 설정(`config-repo/`의 서비스별 yml)에 있다.

## 면접 포인트
- "스프링 부트에서는 persistence.xml이 왜 없나?" → 자동 설정이 `application.yml`로 `EntityManagerFactory`를 만들고 엔티티를 패키지 스캔으로 찾기 때문.

## 참고
- Jakarta Persistence 명세 "Persistence Units"
- Spring Boot 문서 "Data Access - Using Spring Data JPA"
