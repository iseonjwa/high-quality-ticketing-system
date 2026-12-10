---
title: Gradle 모듈이란 무엇인가
date: 2026-12-02
updated: 2026-12-02
asker: kye
level: 기초
tags: [gradle, multi-module, build, monorepo]
---

# Gradle 모듈이란 무엇인가

## 질문
Gradle 모듈이 무엇인가.

## 짧은 답
- Gradle 모듈(Gradle 용어로는 하위 프로젝트, subproject)은 한 저장소 안에서 따로 빌드되는 단위다. 모듈마다 자기 소스 코드(`src`), 자기 빌드 설정(`build.gradle`), 자기 결과물(jar)을 가진다.
- 루트의 `settings.gradle`에 `include`로 적은 폴더가 모듈이 된다.
- 모듈끼리는 `implementation project(':common')`처럼 의존을 선언해야만 상대 코드를 쓸 수 있다. 선언하지 않은 모듈의 클래스는 import조차 안 된다.
- 이 프로젝트는 서비스 하나가 모듈 하나다. 한 저장소(모노레포)에 여러 서비스를 두면서도 각자 따로 빌드·배포한다.

## 자세히

### 1. 패키지와의 차이
| | 패키지 | Gradle 모듈 |
|---|---|---|
| 무엇 | 소스 안의 폴더(이름공간) | 빌드 단위(별도 `build.gradle`, 별도 jar) |
| 서로 참조 | 같은 모듈 안이면 import만 하면 된다 | 의존을 선언해야 한다. 선언 안 하면 컴파일 오류 |
| 경계를 지키는 힘 | 약하다. 규칙·리뷰로 지킴 | 강하다. 빌드가 막아 준다 |
| 라이브러리 | 모듈 전체가 같은 의존성을 공유 | 모듈마다 다른 라이브러리 |

### 2. 모듈로 나누면 얻는 것
- 경계 강제: `common`은 서비스 코드를 import할 수 없다. 의존을 선언하지 않았기 때문이다.
- 따로 빌드·배포: 결제 서비스만 고치면 결제 모듈만 빌드해 결제 서비스 이미지만 다시 만든다.
- 모듈마다 필요한 라이브러리만: reservation-service는 Redis·Kafka·JPA를, gateway는 WebFlux를 쓴다.
- 공통 코드 재사용: 여러 서비스가 쓰는 코드를 `common` 모듈 하나에 두고 각자 의존한다.

### 3. 모듈은 왜 나누나: 소스·빌드 설정·결과물을 따로 가지는 이유 (추가 질문)
"유지보수가 쉽고 테스트가 편하다"는 결과이고, 그렇게 되는 구체적인 이유는 다음과 같다.

| 따로 가지는 것 | 그래서 생기는 일 | 이 프로젝트 예 |
|---|---|---|
| 결과물(jar) | 서비스마다 따로 실행·배포·확장한다. 바뀐 서비스만 다시 만들어 올린다 | 서비스마다 jar 하나 → Docker 이미지 하나 → 컨테이너 하나 |
| 빌드 설정(의존성) | 모듈마다 필요한 라이브러리만 넣는다. 서로 충돌하는 라이브러리도 다른 모듈이면 같이 쓸 수 있다 | gateway는 WebFlux(리액티브), 다른 서비스는 Web MVC. 한 앱에 둘을 함께 넣으면 스프링이 하나만 고른다. `GatewayClasspathTest`가 gateway에 MVC·JPA가 섞이지 않았는지 확인한다 |
| 소스 코드 | 의존을 선언하지 않은 모듈의 코드는 import할 수 없어, 서비스끼리 코드를 직접 부르는 결합이 생기지 않는다. 서비스 사이는 API·이벤트로만 통신하게 강제된다 | reservation-service가 payment-service 클래스를 import할 수 없다. 결제 결과는 Kafka 이벤트로 받는다 |

덧붙여 얻는 것
- 빌드가 빨라진다: Gradle은 바뀐 모듈과 그 모듈에 의존하는 모듈만 다시 컴파일·테스트하고, 모듈끼리는 병렬로 빌드한다.
- 테스트가 가벼워진다: 모듈 하나의 테스트는 그 모듈의 코드와 라이브러리만 띄운다.
- 담당이 분명해진다: 이 프로젝트는 서비스(모듈)마다 담당자가 있다.
- 공통 코드를 한 곳에: 여러 서비스가 쓰는 응답 형식·인증·Outbox 같은 코드는 `common` 모듈에 두고 각자 의존한다.

## 이 프로젝트에서는
- `settings.gradle`
  ```groovy
  include 'common', 'gateway', 'eureka', 'config-server'
  include 'user-service', 'reservation-service', 'payment-service', 'mock-pg', 'assistant-service'
  include 'system-tests'
  include 'workspace-tools'
  ```
- `reservation-service/build.gradle`은 `implementation project(':common')`으로 공통 모듈을 쓰고, Redis·Kafka·JPA·Flyway 등을 자기만 선언한다.
- 공통 모듈은 하나로 두었다(ADR 0013).
- 모듈 안에서는 다시 업무 모듈(패키지: `concert`, `queue`, `seathold`, `reservation`, `lottery`)과 4계층으로 나눈다. 이 "업무 모듈"은 Gradle 모듈이 아니라 패키지라서, 경계는 빌드가 아니라 규칙(ADR 0034 등)으로 지킨다.

## 면접 포인트
- "멀티 모듈을 왜 썼나?" → 한 저장소에서 서비스별로 따로 빌드·배포하고, 공통 코드는 `common` 모듈로 재사용하며, 모듈 경계를 빌드가 강제하게 하려고.
- "패키지로 나누는 것과 차이는?" → 패키지 경계는 규칙으로 지키지만 모듈 경계는 의존 선언이 없으면 컴파일이 안 되어 빌드가 지킨다.
