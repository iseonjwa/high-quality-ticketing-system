# 결정 기록 (ADR)

되돌리기 어려운 결정과 그 이유를 남긴다. 작성 방법은 [`adr` 스킬](../../.agents/skills/adr/SKILL.md)을 따른다. AI 제안을 두고 내린 결정이면 [`docs/ai-judgments/`](../ai-judgments/README.md)의 기록과 서로 링크한다.

| 번호 | 제목 | 상태 | 날짜 |
|---|---|---|---|
| 0001 | [Java 21 사용](0001-java-21.md) | 채택 | 2026-10-26 |
| 0002 | [공통 모듈 개인 초안의 빌드와 의존성](0002-common-foundation-draft.md) | 대체됨 (0004) | 2026-10-26 |
| 0003 | [같은 저장소의 native Config Server 사용](0003-config-server-native.md) | 채택 | 2026-10-26 |
| 0004 | [전체 워크스페이스와 M1 인증 구축](0004-workspace-auth-bootstrap.md) | 채택 (공통 모듈 구조는 0013, 패키지 이름은 0014로 대체) | 2026-10-26 |
| 0005 | [인증 Redis 장애 시 우선 요청 차단](0005-auth-redis-fail-closed.md) | 채택 (10/27 통합 회의) | 2026-10-26 |
| 0006 | [경로별 인증 판정은 Gateway 한 곳에서만 한다](0006-gateway-single-access-policy.md) | 채택 | 2026-10-27 |
| 0007 | [로그인 5회 실패 잠금과 관리자 비밀번호 초기화](0007-login-lockout-admin-reset.md) | 채택 (10/27 통합 회의) | 2026-10-27 |
| 0008 | [내부 신뢰 모델과 인증 설계](0008-internal-trust-and-auth-design.md) | 설계 중 (SA 유지, 보강 후보 선택 대기) | 2026-10-27 |
| 0009 | [서비스가 Access JWT를 직접 검증하는 방향 선택](0009-service-access-jwt-verification.md) | 철회 (SA 유지) | 2026-10-27 |
| 0010 | [인증 상태 확인과 세션 변경을 사용자 행 잠금으로 직렬화](0010-auth-session-serialization.md) | 채택 (브랜치 구현) | 2026-10-27 |
| 0011 | [앱 검증은 Java·JUnit으로 관리한다](0011-junit-verification-boundary.md) | 대체됨 (0012) | 2026-10-27 |
| 0012 | [개발 도구와 검증을 Java·Gradle로 통일한다](0012-java-gradle-workspace-tools.md) | 채택 (브랜치 구현) | 2026-10-27 |
| 0013 | [공통 모듈은 common 하나로 두고, 메시징만 만들 때 common-messaging으로 분리한다](0013-single-common-module.md) | 채택 (10/27 통합 회의. 메시징도 common에 두는 것으로 조정) | 2026-10-27 |
| 0014 | [패키지 이름은 com.iseonjwa로 한다](0014-package-name-com-iseonjwa.md) | 채택 | 2026-10-27 |
| 0015 | [대기열 입장 처리와 입장 토큰 발급의 안전장치](0015-queue-admission-guards.md) | 제안 (결정 4번의 토큰 응답 위치·쓰기 순서는 0031로 변경) | 2026-10-27 |
| 0016 | [거절된 결제의 토큰 재사용은 Payment와 Reservation이 함께 막는다](0016-payment-declined-token-reuse.md) | 제안 (SA 변경 요청·반효승 협의 필요, 10/28 개정) | 2026-10-27 |
| 0017 | [같은 멱등키 요청이 처리 중이면 202와 기존 paymentId를 돌려준다](0017-payment-idempotency-in-progress.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0018 | [신규 승인 시도만 PG 호출 허가를 TX1 앞에서 얻고, PG 호출 자원은 승인과 복구 두 그룹으로 나눈다](0018-payment-pg-permit-before-tx1.md) | 제안 (SA 변경 요청 필요, 10/28 개정) (11/12 개정: pg-billing 분리) | 2026-10-27 |
| 0019 | [같은 예매에 다른 멱등키로 재요청하면 기존 결제로 응답하고 새 키는 별칭으로 기록한다](0019-payment-new-key-existing-payment.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0020 | [환불 요청은 DB에 영속화해 자동 환불 워커가 처리하고, DLQ에 온 요청도 같은 경로로 복구한다](0020-payment-refund-dlq-manual-check.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0021 | [결제 조회는 소유자 또는 ADMIN만 허용하고 타인 결제는 404로 숨긴다](0021-payment-object-level-authorization.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0022 | [Outbox는 지속 재시도하고, 실제로 바뀐 전이만 이벤트를 만들며, 정리는 미처리 건을 지우지 않는 배치로 한다](0022-outbox-retry-and-retention.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0023 | [PG 호출은 PgClient 포트와 PG 독립 결과 타입으로 나누고, 어댑터는 같은 계약 테스트를 통과한다](0023-payment-pg-client-port.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0024 | [결제는 핵심 지표와 대시보드 1장, 금전 정합성 알림을 MVP에 둔다](0024-payment-observability-metrics.md) | 제안 (SA 변경 요청 필요, 10/28 개정) | 2026-10-27 |
| 0025 | [결제 토큰 키는 환경변수로 주입하고 시작할 때 검증하며, 키 바이트는 기존 JWT 키와 같은 방식으로 해석한다](0025-payment-token-secret-injection.md) | 제안 (SA 변경 요청 필요, 10/28 개정. 키 부분은 0055로 대체) | 2026-10-27 |
| 0026 | [결제 행은 예매당 하나인 논리적 결제로 두고 reservation_id 전체 UNIQUE로 강제한다](0026-payment-one-per-reservation.md) | 제안 (SA 변경 요청 필요, U9 결과에 따라 재검토) | 2026-10-28 |
| 0027 | [예매 서비스는 결제 이벤트를 예매 원장과 대조해 상태별 규칙으로 처리한다](0027-reservation-payment-event-contract.md) | 채택 | 2026-10-28 |
| 0028 | [운영자 복구는 감사되는 Ops 명령으로만 하고 상태를 바꾸는 직접 SQL을 금지한다](0028-payment-ops-commands.md) | 제안 (SA 변경 요청 필요) | 2026-10-28 |
| 0029 | [결제·예매 대사는 결제 서비스가 예매 서비스의 내부 조회 API로 하고, MVP는 기록과 알림만 한다](0029-payment-reservation-reconciliation.md) | 제안 (예매 쪽 API 구현, 대사 작업 남음) | 2026-10-28 |
| 0030 | [테이블 이름은 snake_case 복수형으로 통일한다](0030-table-naming-plural.md) | 제안 (팀 확인 필요, 결제 코드 적용은 ISE-67) | 2026-10-28 |
| 0031 | [대기열 입장 토큰은 토큰 API에서만 발급하고 READY 상태를 둔다](0031-queue-token-api-and-ready-status.md) | 제안 (Gateway·프론트·좌석 선점 확인 필요) | 2026-10-29 |
| 0032 | [좌석 선점 결과 응답에 seatIds를 포함하고 동기형 멱등 재요청 규칙을 고정한다](0032-seat-hold-result-and-idempotency-contract.md) | 채택 (11/1 통합 담당 확정, 예매 흐름 담당 확인 없이) | 2026-10-29 |
| 0033 | [공연장 좌석의 열 번호(row_no)는 정수로 둔다](0033-venue-seat-row-no-int.md) | 제안 (좌석 응답 `row` 형식 변경, 좌석 선점 담당 확인 필요) | 2026-10-30 |
| 0034 | [트래픽 집중 지점 격리와 스케일업을 위해 좌석 선점(seathold)을 별도 모듈로 분리하고 단방향 의존 규칙을 둔다](0034-seathold-unidirectional-module-boundary.md) | 제안 (반효승 확인 필요, ISE-10) | 2026-10-30 |
| 0035 | [포트폴리오 트러블슈팅 검증을 위해 좌석 선점 동시성·데드락 방어와 대사 쿼리를 M4 고도화 단계로 분리한다](0035-defer-seathold-concurrency-and-reconciliation-to-m4.md) | 채택 | 2026-10-30 |
| 0036 | [추첨 배분을 유지하고 측정 시나리오 3종을 설계에 먼저 넣는다](0036-lottery-direction-measurement.md) | 제안 (추첨 담당 결정, 11/15 결과 갱신. 팀 확인 전 선조치 후보고, ISE-269) | 2026-10-29 |
| 0037 | [추첨석은 한 등급에서 떼어 좌석 등급 LOTTERY로 표시하고 일반 선점에서 제외한다](0037-lottery-seat-grade-split.md) | 제안 (좌석 담당·팀 확인 대기, ISE-82) | 2026-10-31 |
| 0038 | [추첨 자동결제 실패는 사유별로 나눠 NOT_SENT만 새 예매로 재시도한다](0038-lottery-payment-failure-by-reason.md) | 제안 (결제 담당 확인 대기, ISE-89) | 2026-10-31 |
| 0039 | [추첨 자동결제는 처음에 일반 결제 PG 그룹을 함께 쓰고, 겹침 문제를 측정한 뒤 나눈다](0039-lottery-billing-shared-approve-group.md) | 대체됨 (0051) | 2026-10-31 |
| 0040 | [프론트는 같은 저장소의 frontend/에 React SPA로 만들고 별도 컨테이너로 띄운다](0040-frontend-react-spa-in-monorepo.md) | 채택 (프론트 담당 결정, Notion 결정 #7을 저장소 기록으로 대체. 연결은 nginx 중계) | 2026-11-02 |
| 0041 | [추첨 시드는 BIGINT가 아니라 BYTEA 32바이트로 저장한다](0041-lottery-seed-bytea-32.md) | 채택 | 2026-11-02 |
| 0042 | [빌링키는 AES-256-GCM으로 암호화해 저장하고 키는 환경변수 BILLING_KEY_SECRET으로만 주입한다](0042-billing-key-aes-gcm-env-secret.md) | 제안 | 2026-11-02 |
| 0043 | [Kafka 소비자·스케줄러 같은 입구는 presentation 계층에 둔다](0043-inbound-adapters-in-presentation.md) | 채택 (11/3 팀 회의, 이동은 ISE-166) | 2026-11-03 |
| 0044 | [배포는 GitHub Actions가 이미지를 GHCR에 올리고, 별도 EC2의 Jenkins가 main 머지 때 배포 EC2에 반영한다](0044-deploy-actions-ghcr-jenkins.md) | 제안 (팀 공유 필요, AWS 계정·인스턴스 크기 미정) | 2026-11-03 |
| 0045 | [로그는 Grafana Alloy로 모아 Loki에 두고 요청마다 한 줄을 남기며, Prometheus 알림은 Alertmanager로 팀 슬랙에 보낸다](0045-logs-loki-alerts-slack.md) | 제안 (팀 공유 필요, 공통 요청 로그는 contract 이슈 ISE-182) | 2026-11-03 |
| 0046 | [부하 측정은 k6를 같은 리전의 임시 EC2에서 돌리고, 오픈 피크 전체 시나리오와 공통 측정 기반을 함께 만든다](0046-load-test-k6.md) | 제안 (팀 공유 필요, ISE-25 분담 확인. 측정용 토큰 키는 2026-11-08 변경) | 2026-11-03 |
| 0047 | [배포는 EC2 한 대에 DB·캐시·브로커까지 띄워 시작하고, 서버를 멈춘 기간(11/7~11/12)에 RDS 등 매니지드 서비스 분리를 검토한다](0047-single-ec2-first-managed-split-review.md) | 채택 (분리는 11/7~11/12 검토) | 2026-11-04 |
| 0048 | [TX1 커밋 응답 유실로 남은 REQUESTED는 재시도가 이어받지 않고, 재확인의 DECLINED(NOT_SENT) 종결을 한계로 둔다](0048-payment-tx1-commit-response-loss.md) | 채택 (ISE-169, 재시도 이어받기 안은 거부) | 2026-11-09 |
| 0049 | [내부 AI 상담은 별도 모듈 assistant-service로 두고, 벡터 DB 없이 키워드 검색 + Claude citations로 답하며, 키가 없거나 장애면 검색 모드로 강등한다](0049-assistant-service-claude-api.md) | 채택 | 2026-11-09 |
| 0050 | [Gateway auth-redis 차단기는 Redis 장애만 세고, 자기 과부하는 bulkhead가 거절하며 거절 비율은 경보로 따로 본다](0050-gateway-auth-redis-breaker-bulkhead-split.md) | 채택 (2026-11-13 선조치 후보고, 대기열 담당 사후 확인. SA 9-4·9-5의 Gateway 블랙리스트 Redis 값 대체) | 2026-11-11 |
| 0051 | [추첨 자동결제는 결제 명령 소비자를 파티션 수만큼 늘리고, 자동결제 전용 PG 허가(pg-billing)로 일반 결제와 나눈다](0051-lottery-billing-consumer-concurrency-and-billing-bulkhead.md) | 채택 (11/12 결제 담당 합의·구현 `#521`. 일반 결제 허가는 24–30(지금 30, ISE-246 뒤 확정). 0039 대체. D10 선점 30분 근거 정정 포함) | 2026-11-11 |
| 0052 | [운영 요청 로그는 5xx·끊긴 요청·200ms 이상만 남기고, 정상 요청은 트레이스와 지표로 본다](0052-request-log-problems-only-in-operation.md) | 채택 (2026-11-13 선조치 후보고, 결제 담당 사후 확인. 0045 결정 2의 운영 기본값 대체, 1단계 Gateway, 2단계 서비스 11/16 ISE-286) | 2026-11-12 |
| 0053 | [입장 토큰은 좌석 선점이 성공한 순간 소모하고, 소모 여부는 선점 트랜잭션의 DB 고유 제약으로 확인한다](0053-entry-token-consume-on-hold.md) | 채택 (2026-11-14, ISE-207 contract. 대기열 정리는 트랜잭션 밖 이벤트 발행(12/11 ISE-317), 거절은 403. 프런트 구현 남음. SA 7-3 "1회용이 될 수 없다" 중 선점 API 부분 대체) | 2026-11-12 |
| 0054 | [회차 좌석 배치 캐시(P4b)는 Redis가 아니라 reservation-service 메모리에 둔다](0054-seat-layout-local-cache.md) | 제안 (최권우 측정 코드와 비교 측정 뒤 결정) | 2026-11-08 |
| 0055 | [결제 토큰은 비대칭 서명(ES256)으로 하고, 개인키는 예매 서비스에만 공개키는 결제 서비스에만 준다](0055-payment-token-asymmetric-signature.md) | 제안 (ISE-245 contract. 발급기 담당 확인 뒤 채택. SA 7-3 HMAC·0025의 키 부분 대체) | 2026-11-12 |
| 0056 | [접수형 선점 요청의 좌석이 여러 구역에 걸치면 가장 작은 구역을 메시지 키로 쓴다](0056-async-seat-hold-key-for-mixed-sections.md) | 채택 (ISE-16, SA 10-1 키 형식 유지) | 2026-11-12 |
| 0057 | [접수형 선점은 접수에서 이미 잡힌 좌석을 즉시 거절하고, 모드는 기동 시 정하며, 결과 조회는 모드와 상관없이 연다](0057-async-seat-hold-intake-and-mode.md) | 채택 (ISE-16. 접수형 POST 즉시 409는 ISE-120 담당 확인 뒤 확정. 11/16 ISE-255: 비상 동기형 전환은 범위 밖) | 2026-11-12 |
| 0058 | [접수형으로 시작한 선점 요청은 동기형 서버가 같은 키로 다시 받아도 202로 답한다](0058-sync-replay-of-async-requests.md) | 채택 (ISE-16, 계약 3-2 ⑦) | 2026-11-12 |
| 0059 | [구역·매수만 받아 서버가 좌석을 고르는 자동 배정 선점을 FOR UPDATE SKIP LOCKED로 더하고, 멱등은 조건 문자열로 비교한다](0059-seat-auto-assign-skip-locked.md) | 제안 (ISE-264, 강민 위임 야간 작업 선조치 후보고, 좌석 선점 담당 사후 확인) | 2026-11-16 |
| 0060 | [측정·시연용 시드 공연장을 15,000석에서 1,500석으로 줄이고, 기존 시드 좌석을 숨기는 새 마이그레이션으로 바꾼다](0060-seed-venue-1500-seats.md) | 제안 (ISE-291 contract, 11/16 팀 합의, PR 리뷰로 확정. SA 3-3·6-5·12-9의 15,000석 기준 대체) | 2026-11-16 |
| 0061 | [동기형 좌석 선점의 잠금 대기 상한을 500ms에서 50ms로 줄이고, SKIP LOCKED는 쓰지 않는다](0061-seat-hold-lock-timeout-50ms.md) | 채택 (ISE-261, SA 9-4의 500ms 대체) | 2026-11-13 |
| 0062 | [동기형 선점은 읽은 좌석 상태로 먼저 거절하고, 좌석 UPDATE를 트랜잭션 끝으로 옮기고, 동시 처리 상한을 둔다](0062-seat-hold-structure-precheck-reorder-limit.md) | 채택 (ISE-261. 동시 처리 상한은 기본 끔이고, 11/17 배포 측정(ISE-296) 뒤 운영에서도 켜지 않기로 함) | 2026-11-13 |
| 0063 | [API 문서는 springdoc으로 서비스마다 만들고, Swagger UI는 Gateway의 /api/docs 한 곳에서 띄운다](0063-swagger-ui-at-gateway.md) | 채택 (ISE-295) | 2026-11-16 |
| 0064 | [reservation-service DB 커넥션 풀은 5를 유지하고, 풀 크기 재측정은 커넥션 대기가 다시 주 병목일 때 한다](0064-reservation-db-pool-keep-5.md) | 채택 (ISE-237) | 2026-11-16 |
| 0065 | [추첨 트랜잭션에서 낙첨 일괄 갱신을 빼고, 커밋 뒤 5,000행 청크로 마저 바꾼다](0065-lottery-draw-lost-settle-in-chunks.md) | 채택 (12/3 팀 합의. D8의 낙첨 갱신 부분 대체) | 2026-11-26 |
