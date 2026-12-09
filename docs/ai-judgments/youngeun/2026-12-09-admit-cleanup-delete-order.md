---
title: 대기열 Lua의 만료 정리 순서를 waiting 먼저로 바꾸자는 AI 제안을 받아들임
date: 2026-12-09
updated: 2026-12-09
judge: youngeun
ai: Claude Code
verdict: 수용
area: 대기열
presentation: 후보
shared: 예
---

# 대기열 Lua의 만료 정리 순서를 waiting 먼저로 바꾸자는 AI 제안을 받아들임

## 맥락
- 해결하려던 작업: 이력서 문제 해결 항목(토큰 만료 뒤 남은 대기 번호로 재입장하던 틈, 2026-10-29)을 다시 설명받던 중이었다.
- 사용자 질문: "희박한 확률로 입장 처리가 만료된 기록을 지우고 대기열에서 빼기 전에 오류가 발생하면? 대기번호만 남는 거 아냐?"
- AI 활용 방식: `admit.lua`, `enter.lua`, `position.lua`, `issue-token.lua`와 ADR 0031을 읽게 하고 그 경우의 동작을 확인하게 했다.

## AI 제안
- 사용자 지적이 맞다고 했다. `admit.lua`는 `ZREM issued` → `ZREM waiting` 순서라 그 사이에 멈추면 발급 기록 없이 대기 번호만 남는다. Redis Lua는 실행 중 오류가 나도 앞의 쓰기를 되돌리지 않는다.
- 이 상태는 ADR 0031 결정 7(만료된 `issued`를 만나면 함께 지움)로 잡히지 않는다. 결정 11(차례 유효 시간 1분)이 막지만, `admitLog`에서 차례가 온 시각을 못 찾으면 유효로 보는 분기가 있어 한 겹뿐이다.
- 순서를 `ZREM waiting` → `ZREM issued`로 바꾸자고 제안했다. 중간에 끊겨도 만료된 `issued`만 남고, 이 상태는 진입·순번 조회·토큰 발급이 이미 처리한다.
- 오류 주입 테스트로 순서를 고정하자고 했다. `waiting` 키를 ZSET이 아닌 값으로 두면 `ZREM waiting`이 WRONGTYPE으로 실패한다.

## 판단
- 결과: 수용
- 판단자: youngeun
- 근거: 미기재("admit.lua 순서 바꾸고 테스트 추가해줘")
- 검토한 대안: 차례 유효 시간 규칙(결정 11)에만 맡기고 그대로 두기

## 반영
- 코드: `reservation-service/src/main/resources/redis/queue/` `admit.lua`, `enter.lua`, `issue-token.lua` 만료 정리 순서 변경
- 테스트: `RedisQueueRepositoryTest` 입장 처리 `만료_정리_중_waiting을_지우다_실패해도_만료된_issued는_남는다`, 진입·토큰 발급 `만료_기록을_지우다_waiting에서_실패해도_만료된_issued는_남는다`
- ADR: [0031](../../decisions/0031-queue-token-api-and-ready-status.md) 결정 7에 정리 순서 항목 추가(2026-12-09)
- 진입·토큰 발급 Lua(`enter.lua`, `issue-token.lua`)의 만료 분기도 같은 순서로 바꾸고, 각 경로에 같은 오류 주입 테스트를 더했다(사용자 요청 "enter.lua랑 issue-token.lua도 순서 맞춰줘").
- 바꾼 순서에서 남는 "만료된 issued만 있음" 상태를 대기열 Lua 여섯 개가 모두 맞게 처리하는지 코드를 읽어 확인했다(사용자 질문 "그에 따른 문제도 생기지 않아?").

## 검증
- `./gradlew :reservation-service:test --tests '*RedisQueueRepositoryTest'`(테스트 Redis `compose.test.yml`): 69건 통과, 실패 0
- 세 Lua를 잠시 이전 순서로 되돌려 같은 명령을 돌리면 69건 중 3건이 실패했다(새로 더한 테스트 수와 같음). 되돌린 뒤 다시 69건 통과를 확인했다

## 판단 이력
- 2026-12-09 수용: admit.lua 만료 정리 순서를 waiting 먼저로 바꾸고 오류 주입 테스트 추가
- 2026-12-09 확장: 같은 순서를 enter.lua·issue-token.lua에도 적용

## 발표·면접 포인트
- 롤백이 없는 Redis Lua에서 여러 단계를 쓸 때는 어디서 끊겨도 처리할 수 있는 상태가 남도록 쓰기 순서를 고른다. 토큰 발급(기록 먼저, 대기 번호 나중)과 만료 정리(대기 번호 먼저, 기록 나중)는 방향이 반대지만 같은 원칙이다.
- 10/29에 막은 틈을 "정리하는 쪽이 끊기면?"으로 다시 따라가 한 겹뿐인 방어를 찾았다.
