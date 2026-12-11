---
title: H2를 메모리에서, DB를 따로 띄우지 않고 실행한다는 것은 무슨 뜻인가
date: 2026-12-08
updated: 2026-12-08
asker: kye
level: 기초
tags: [h2, database, test, embedded, in-memory]
---

# H2를 메모리에서, DB를 따로 띄우지 않고 실행한다는 것은 무슨 뜻인가

## 질문
H2는 DB를 따로 띄우지 않고 메모리에서 실행할 수 있다는데, 무슨 말인가.

## 짧은 답
두 가지가 합쳐진 말이다.
- 따로 안 띄운다(임베디드): H2는 자바로 만든 DB라 jar 하나로 들어온다. 내 앱이 실행될 때 앱 안에서 같이 돈다. PostgreSQL처럼 설치하거나 Docker로 켜 둘 필요가 없다.
- 메모리에서(인메모리): 데이터를 디스크 파일이 아니라 RAM에만 둔다. 앱이 꺼지면 데이터도 사라진다.

## 자세히

### 비유
PostgreSQL은 옆 건물에 있는 도서관이다. 먼저 문을 열어 둬야(서버 실행) 하고, 책을 빌리려면 걸어가야(네트워크) 한다.
H2 인메모리는 내 책상 위 메모장이다. 따로 열 필요 없이 바로 쓰고, 퇴근하면(앱 종료) 버린다.

### 설정 모습
```yaml
# PostgreSQL: 미리 켜 둔 서버에 네트워크로 접속
spring.datasource.url: jdbc:postgresql://localhost:5432/ticketing

# H2 인메모리: 앱 안에서 바로 만들어 RAM에 저장
spring.datasource.url: jdbc:h2:mem:testdb
```
H2는 `jdbc:h2:file:./data/db`처럼 파일에 저장하는 방식, 별도 서버로 띄우는 방식도 있다. "메모리"와 "임베디드"는 따로 고를 수 있는 선택지다.

### 왜 쓰나
- 테스트가 빠르고 준비가 없다. DB를 설치하거나 켜지 않아도 `./gradlew test`만으로 돈다.
- 매번 빈 DB로 시작해서 테스트끼리 데이터가 섞이지 않는다.
- 스프링 부트는 H2가 클래스패스에 있고 DB 설정이 없으면 자동으로 인메모리 H2를 붙인다.

### 주의
H2는 PostgreSQL이 아니다. 문법과 동작이 조금씩 다르다(PostgreSQL 전용 함수, `FOR UPDATE SKIP LOCKED`, JSON 타입, 잠금 동작 등). 그래서 H2에서 통과한 테스트가 실제 DB에서 실패할 수 있다. 실제 DB와 같은 동작을 확인해야 하면 Docker로 진짜 PostgreSQL을 띄워 테스트한다(Testcontainers나 docker compose).

## 이 프로젝트에서는
- `common` 모듈만 테스트에서 H2를 쓴다(`common/build.gradle`의 `testRuntimeOnly 'com.h2database:h2'`). `JpaAuditingTest`가 생성·수정 시각이 자동으로 채워지는지처럼 DB 종류와 상관없는 JPA 기능만 확인하기 때문이다.
- 서비스 통합 테스트는 실제 PostgreSQL을 쓴다(`compose.test.yml`, `docs/guides/testing.md`). 결제의 `FOR UPDATE SKIP LOCKED`나 네이티브 SQL처럼 PostgreSQL에서만 의미 있는 동작을 확인해야 해서다.

## 면접 포인트
- "테스트에 H2를 쓰는 장단점은?" → 빠르고 준비가 필요 없다. 대신 운영 DB와 문법·동작이 달라 운영에서만 나는 오류를 못 잡는다. 그래서 DB 고유 동작은 Testcontainers 등으로 실제 DB에서 검증한다.

## 참고
- H2 Database 문서 "Database URL Overview"(mem, file, tcp)
- Spring Boot 문서 "Embedded Database Support"
