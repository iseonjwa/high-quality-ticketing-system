# youngeun AI 판단 기록

youngeun이 AI 응답·제안에 내린 판단이다. 작성 절차는 [`ai-judgment` 스킬](../../../.agents/skills/ai-judgment/SKILL.md)을 따른다. 최신이 위로 온다. `공통`이 `예`인 기록은 [팀 공통 판단](../README.md#팀-공통-판단)에도 올라간다.

## 개별 기록

거부 판단은 굵게 표시한다.

| 날짜 | 판단 대상 | AI | 판단 | 공통 | 발표 후보 | 기록 |
|---|---|---|---|---|---|---|
| 2026-12-10 | **"몰리면 작은 지연은 묻히지 않나"라는 질문을 AI가 비동기 비교로 잘못 읽어 답한 것을 바로잡음** | Claude Code | **거부** | 아니오 | 아님 | [기록](2026-12-10-l7-saturation-question-misread.md) |
| 2026-12-10 | **입장 토큰 정리 리팩터링에서 "리팩터링 → 테스트 → 측정" 순서를 거부하고 바꾸기 전 기준선부터 재기로 함** | Claude Code | **거부** | 아니오 | 아님 | [기록](2026-12-10-measure-baseline-before-refactor.md) |
| 2026-12-10 | **측정 중 PC 부하가 섞인 비교 측정을 "짝지어 비교하면 충분하다"는 AI 제안 대신 전부 다시 재기로 함** | Claude Code | **거부** | 아니오 | 아님 | [기록](2026-12-10-remeasure-after-noisy-run.md) |
| 2026-12-09 | **입장 명단 하나의 점수를 차례 시각에서 발급 시각으로 바꾸자는 AI 설계를 만료 구분이 안 된다고 지적함** | Claude Code | **거부** | 아니오 | 아님 | [기록](2026-12-09-admission-list-single-score-flaw.md) |
| 2026-12-09 | 대기열 Lua 세 곳(입장 처리·진입·토큰 발급)의 만료 정리 순서를 waiting 먼저로 바꾸자는 AI 제안을 받아들이고 오류 주입 테스트 추가 | Claude Code | 수용 | 예 | 후보 | [기록](2026-12-09-admit-cleanup-delete-order.md) |
| 2026-12-08 | **EntityManager가 커넥션을 여러 개 쥐냐는 질문을 "동시에"로 잘못 이해한 AI 답을 지적하고, 커넥션을 쥐는 시점을 다시 물음** | Claude Code | **거부** | 아니오 | 아님 | [기록](2026-12-08-entity-manager-connection-question-misread.md) |
| 2026-11-15 | 입장 토큰 유효 시간이 설정과 상수(EntryTokenClaims.TTL) 두 곳에 있는 문제를 설정 하나로 모으고, ISE-282와 나눠 ISE-283으로 진행하자는 AI 추천을 받아들임 | Claude (Cowork) | 수용 | 예 | 아님 | [기록](2026-11-15-entry-token-ttl-single-source.md) |
| 2026-11-15 | **진입·순번 조회의 READY 판정을 앱에 두고 후속 이슈로 미루자는 AI 답·추천을 거부하고, ISE-282에서 Lua가 READY까지 돌려주게 바꿈** | Claude (Cowork) | **거부** | 예 | 후보 | [기록](2026-11-15-queue-ready-decided-in-lua.md) |
| 2026-11-14 | 대기열 지표를 입장 처리 Lua에 얹자는 AI 첫 설계를 되물어 읽기 전용 Lua·회차 합계 게이지로 바꾸고, 이름은 admittedUnissued로 함 | Claude | 부분 수용 | 예 | 후보 | [기록](2026-11-14-queue-metrics-design.md) |
| 2026-11-13 | **입장 토큰 소모 뒤 issued 정리를 이벤트 리스너로 유지하자는 AI 추천을 거부하고, 선점 쪽이 트랜잭션 밖에서 대기열 메서드를 jti와 함께 부르게 함** | Claude | **거부** | 예 | 후보 | [기록](2026-11-13-entry-token-discard-method-call.md) |
| 2026-11-12 | 대기열 Redis 차단기 값을 Gateway와 같게 두되 느린 호출을 50ms 대신 100ms로, 공통 Redis 시한을 200ms로 올림 | Claude | 부분 수용 | 예 | 후보 | [기록](2026-11-12-queue-redis-circuit-breaker-values.md) |
| 2026-11-11 | 대기열 Redis 시한 초과를 503으로 바꾸는 위치로 저장소에서 대기열 예외로 바꾸는 안(A)을 고름 | Claude | 수용 | 예 | 후보 | [기록](2026-11-11-queue-redis-timeout-503-layer.md) |
| 2026-11-10 | E 값 재측정에서 데운 단계 멈춤 기준을 오류율 10%·p95 1초로 바꾸는 추천을 받고, 워밍업의 초당 3,000명 구간은 뺌 | Claude Code | 부분 수용 | 예 | 후보 | [기록](2026-11-10-e-values-warm-stop-rule.md) |
| 2026-11-10 | 식은 Gateway 측정 결과 문서: "제한시간 1s 실패" 대신 "100ms 시한 초과가 1.0s로 기록됐을 가능성"으로 고쳐 쓰자는 정정 수용 | Claude Code | 수용 | 예 | 후보 | [기록](2026-11-10-slow-call-threshold-cold-gateway.md) |
| 2026-11-10 | bulkhead 비교 전에 워밍업 방식부터 확인(3번)하고, 덤 몰림 포함 워밍업을 표준으로 정함 | Claude Code | 수용 | 예 | 후보 | [기록](2026-11-10-bulkhead-comparison-warmup-standard.md) |
| 2026-11-10 | **배포 Q1 auth-redis 차단기 열림: 측정용 차단기 기준 완화(3번) 거부, 워밍업 뒤 재측정(1번) 선택** | Claude Code | **거부** | 예 | 후보 | [기록](2026-11-10-no-breaker-relax-for-measurement.md) |
| 2026-11-09 | Q1-d 로컬 확인: 출발 대기를 다시 계산하는 방식으로 고치고, Q1 ↔ Q1-d 수치 비교는 배포 서버로 넘김 | Claude Code | 수용 | 예 | 후보 | [기록](2026-11-09-q1d-local-limit-and-clock-drift.md) |
| 2026-10-29 | 입장 토큰 회차 비교: 선점 경로를 /schedules/{scheduleId}/reservations로 바꾸고 Gateway가 경로로 비교 | Claude (Cowork) | 수용 | 예 | 아님 | [기록](2026-10-29-entry-token-schedule-check-path.md) |
| 2026-10-29 | **대기열 설계 설명 중 AI 근거 두 가지(멱등성, issued 선기록의 자동 복구)를 틀렸다고 지적** | Claude (Cowork) | **거부** | 예 | 후보 | [기록](2026-10-29-queue-ai-reasoning-corrections.md) |
| 2026-10-29 | 대기열: 토큰 API 분리, READY 상태, 진입·순번 조회 같은 상태 응답, 순번 조회 읽기 전용, jti 계산 | Claude (Cowork) | 부분 수용 | 예 | 후보 | [기록](2026-10-29-queue-token-api-ready.md) |
| 2026-10-27 | 대기열 입장 토큰 발급: 발급 기록(issued)을 남기는 B안 선택, 입장 처리 중복 방지·sub 확인 보강 | Claude (Cowork) | 수용 | 예 | 후보 | [기록](2026-10-27-queue-admission-guards.md) |

## 일지

- [2026-12-11](daily/2026-12-11.md)
- [2026-12-10](daily/2026-12-10.md)
- [2026-11-15](daily/2026-11-15.md)
- [2026-11-11](daily/2026-11-11.md)
- [2026-11-10](daily/2026-11-10.md)
- [2026-11-09](daily/2026-11-09.md)
