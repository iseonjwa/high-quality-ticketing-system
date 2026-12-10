---
title: EntityManager와 커넥션 질문을 AI가 다르게 이해해 답한 것을 지적하고 질문을 다시 짚었다
date: 2026-12-08
updated: 2026-12-08
judge: youngeun
ai: Claude Code
verdict: 거부
area: 기타
presentation: 아님
shared: 아니오
---

# EntityManager와 커넥션 질문을 AI가 다르게 이해해 답한 것을 지적하고 질문을 다시 짚었다

## 맥락
- 해결하려던 작업: JPA 학습 중 EntityManager와 DB 커넥션의 관계를 이해하려 했다.
- AI 활용 방식: "EntityManager 하나는 커넥션을 여러 개 쥐기도 하나"라고 물었다.

## AI 제안
"동시에 여러 개를 쥐지 않는다"고 답한 뒤, 요청 하나가 `REQUIRES_NEW`로 EntityManager와 커넥션을 둘씩 쥐는 경우와 커넥션 풀 고갈 주의점을 길게 설명했다. 또 "트랜잭션 밖에서는 SQL마다 빌리고 돌려줄 수 있다"고 덧붙였다.

## 판단
- 결과: 거부(질문을 잘못 이해한 답이라고 지적)
- 판단자: youngeun
- 근거: 묻고 싶었던 것은 "동시에"가 아니라 "EntityManager A가 커넥션 1을 쥐었다 놓고 커넥션 2를 쥐었다 놓기도 하나"였다. 이어서 스프링 없이 JPA만 쓸 때 커넥션을 쥐는 시점이 EntityManager 생성, 트랜잭션 생성, `begin()` 중 언제인지 물었다.
- 검토한 대안: 없음

## 반영
- 학습 노트 `docs/learning/youngeun/qna/2026-12-08-what-is-entity-manager.md`에 "스프링 없이 JPA만 쓸 때 커넥션을 언제 쥐고 놓나"를 더했다. 결론: `begin()`에서 빌리고 `commit()`·`rollback()`에서 돌려주며, 같은 EntityManager로 다시 `begin()`하면 다른 커넥션을 받을 수 있다.
- 다시 확인하는 과정에서 앞 답의 "트랜잭션 밖에서는 SQL마다 빌리고 돌려준다"도 Hibernate 기본 설정에서는 틀린 것으로 드러나 노트에서 고쳤다. 기본 방식은 트랜잭션이 끝나거나 EntityManager를 닫을 때까지 쥔다.

## 검증
이 프로젝트가 받은 hibernate-core 6.6.53.Final의 `AbstractLogicalConnectionImplementor.begin`(커넥션을 얻어 `setAutoCommit(false)` 호출), `LogicalConnectionManagedImpl`(기본 `DELAYED_ACQUISITION_AND_RELEASE_AFTER_TRANSACTION`, 문장 후 반납은 `AFTER_STATEMENT` 모드에서만) 바이트코드를 `javap`로 확인했다.

## 판단 이력
- 2026-12-08 거부: 질문 의도와 다른 답을 지적하고 질문을 구체화했다.

## 발표·면접 포인트
- AI가 그럴듯하지만 질문과 어긋난 답을 길게 내놓을 수 있어, 묻고 싶은 것을 시간 순서·조건으로 구체화해 다시 물었다.
