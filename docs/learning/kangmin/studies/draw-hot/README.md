# 이선좌 E2: 추첨 낙첨 갱신 원인 분해 (2026-12-09)

- 질문: 응모 30만 건 추첨에서 낙첨 상태 변경이 왜 시간의 대부분을 먹나. 낙첨 처리가 도는 동안 다른 요청은 얼마나 느려지나.
- 원래 작업 위치: 로컬 브랜치 `study/draw-hot` 커밋 `e0c54d7c`·`8879116f`. 측정 코드는 이 저장소 `reservation-service/src/test/java/com/iseonjwa/reservation/lottery/application/LotteryDrawHotMeasureTest.java`로 옮겼다(환경 변수 `DRAW_HOT_MEASURE=1`일 때만 돈다). 원자료는 이 폴더의 `results-raw.md`·`raw/`.
- 몫: 실험 설계(무엇을 바꾸고 무엇을 잴지, 판단 기준)는 강민이 정한 실험 방향(E2)을 따름. 측정 코드 작성과 실행은 AI 코딩 도구(위임). 낙첨 분리 구현은 강민 PR `#751`(12/03 병합, ADR 0065 채택은 팀).
- 관련 PR: `#751`(낙첨 청크 분리), ADR 0065.
- 지난 측정(3,312 → 443ms, 개인 포크 PR 2)과의 차이: 그때는 앞 회차가 남긴 죽은 행 약 250만 개가 쌓인 채 쟀다. 이번에는 회차마다 새 DB(Flyway clean + migrate), 전·후를 번갈아 5회씩. **12/09부터 이 사례의 기준 숫자는 이번 측정값이다.**

## 한 줄 결론
- 추첨 트랜잭션 평균 3,718 → 533ms(86% 단축, 전후 5회씩). 대가로 낙첨 처리 총시간 3,142 → 5,217ms(66% 증가).
- 낙첨 30만 행 갱신은 HOT 0%. 모든 행의 새 버전이 다른 페이지에 쓰여 테이블 31.5 → 62.3MB, 인덱스 합 28.9 → 52.9MB, WAL 208.5MB.
- 원인은 "상태 열이 인덱스 키"만이 아니라 "페이지에 빈자리가 없음"이 먼저다. 상태 열을 모든 인덱스에서 빼도 HOT 0%, fillfactor 90을 더해도 약 10%.
- 인덱스 변형은 시간 차이가 회차 편차 안이고, 조회 7개가 순차 스캔으로 회귀해 채택하지 않는다.
- 낙첨 처리 중 다른 회차 응모 p95: 처리 없음 21.1ms, 한 문장 54.8ms, 청크 5,000 18.3ms(3회 평균, DB 수준).

## 바꾼 것
- 전(`3df9964d` 방식): 추첨 트랜잭션 안에서 `UPDATE … SET status='LOST' WHERE lottery_id=? AND status='ENTERED'` 한 문장.
- 후(main `87bcbada`): 추첨 커밋 뒤 `markLostChunk` 5,000행씩 별도 트랜잭션(`LotteryDrawService.settleLost`).
- 변형(원인 확인용 대조, 채택 안 함)
  - V0: 현재 인덱스.
  - V1a: `(lottery_id, status, draw_rank)` → `(lottery_id, draw_rank) WHERE draw_rank IS NOT NULL`. 부분 인덱스 `won_unassigned`(`WHERE status='WON'`)는 남김.
  - V1: V1a + `won_unassigned`를 `WHERE draw_rank IS NOT NULL AND reservation_id IS NULL`로. 어떤 인덱스(부분 인덱스 WHERE 포함)에도 `status`가 없음.
  - V2F90: V1 + 테이블 fillfactor 90(응모 넣기 전에 설정).

## 1. 전후 재측정 (5회씩, 전·후 번갈아, 회차마다 새 DB)

| 방식 | 추첨 트랜잭션 ms | 낙첨 처리 ms | 합계 ms |
|---|---|---|---|
| 전(한 트랜잭션) | 3,718 (3,337~4,728) | 3,142 (2,849~3,742) | 3,718 (3,337~4,728) |
| 후(청크 5,000) | 533 (455~705) | 5,217 (4,952~5,471) | 5,751 (5,408~6,177) |

- 전 방식은 낙첨 처리가 트랜잭션 안이라 합계가 곧 트랜잭션 시간. 낙첨 처리가 평균 85%.
- 후 방식 낙첨 처리가 더 긴 이유(가설, 미측정): 청크마다 하위 질의가 처음부터 다시 훑으며 이미 LOST로 바뀐 행을 건너뜀. 청크별 시간은 재지 않음.
- 10초 제한에 닿는 응모 수: 30만 건 3,718ms를 직선 연장하면 약 80만 건(산출치, 확인 안 함).

## 2·3. 원인 분해와 인덱스 변형 (30만 행 한 문장 낙첨 UPDATE, 각 5회)

조건: 회차마다 Flyway clean + migrate → 응모 30만 → 테이블 `autovacuum_enabled=false` → `VACUUM ANALYZE` → `CHECKPOINT` → 추첨(2,334행 갱신) → `CHECKPOINT` → 측정. 통계는 `pg_stat_force_next_flush()` 뒤 300ms 기다려 읽음. WAL은 `pg_wal_lsn_diff`.

| 변형 | 갱신 ms | 낙첨 갱신 HOT | WAL | full-page image | 테이블 | 인덱스 합 |
|---|---|---|---|---|---|---|
| V0 | 3,152 (2,912~3,814) | 0% | 208.5MB | 12,227 | 31.5 → 62.3MB | 28.9 → 52.9MB |
| V1a | 2,808 (2,472~3,332) | 0% | 185.3MB | 12,200 | 31.5 → 62.3MB | 27.2 → 49.0MB |
| V1 | 2,830 (2,471~3,377) | 0% | 184.8MB | 12,244 | 31.5 → 62.3MB | 27.2 → 49.0MB |
| V2F90 | 2,967 (2,328~4,014) | 약 10.4% | 176.3MB | 11,684 | 34.5 → 65.1MB | 27.1 → 48.9MB |

- V0 인덱스별 증가(1회차): 기본 키 6.4 → 12.9MB, `(lottery_id, user_id)` 9.0 → 18.1MB, `request_id` 11.5 → 18.2MB, `(lottery_id, status, draw_rank)` 2.0 → 3.9MB, 부분 인덱스 2개 변화 없음.
- 테이블이 두 배 = 모든 행의 새 버전이 다른 페이지에 쓰임. 그래서 `status`와 무관한 인덱스까지 거의 두 배.
- `status`를 인덱스에서 빼면 WAL 11% 감소(208.5 → 185MB). 시간은 편차 안.
- fillfactor 90은 빈자리 10%만큼만 HOT(30,884행). 전부 HOT로 만들려면 페이지 절반 이상을 비워야 함(가설, 미측정).
- 부분 인덱스 WHERE의 `status`가 HOT를 막는지는 V1a·V1 모두 HOT 0이라 가릴 수 없음(빈자리 부족이 먼저 막음). 문서상 규칙일 뿐 측정으로 확인 못 함.
- 주의: `n_tup_upd` 차이가 1~4회차에 300,000으로 나옴. 추첨 갱신 2,334건이 측정 전 스냅샷에 반영되지 않아 섞인 값. V2F90 5회차만 297,666으로 깨끗. V1의 HOT 2,334는 추첨 갱신분으로 보이나 왜 V1에서만인지 확인 못 함.

## 3. 실행 계획 V0 대비 V1 (낙첨 처리 뒤, 1회)

| 쿼리 | V0 | V1 | V1 계획 |
|---|---|---|---|
| lockNextUnassignedWinner | 0.81ms | 67.5ms | Seq Scan |
| sumTakenSeats | 0.25ms | 50.9ms | Parallel Seq Scan |
| findWaitlistRows | 0.41ms | 35.7ms | Parallel Seq Scan |
| countUnsettledWinners | 1.41ms | 47.8ms | Parallel Seq Scan |
| markLostChunk(빈 상태) | 0.12ms | 61.6ms | Seq Scan |
| findLostPendingIds | 0.12ms | 32.1ms | Parallel Seq Scan |
| findFinishDueIds | 0.17ms | 13.5ms | Parallel Seq Scan |
| myEntry·cancelIfOpen | 0.04·0.04ms | 0.03·0.04ms | 변화 없음 |

- 낙첨 처리 전(ENTERED 29.7만)에는 V0도 markLostChunk·findLostPendingIds가 Seq Scan.

## 4. 청크 크기별 다른 요청 영향 (각 3회, 순서 회전)

방식: HTTP가 아닌 DB 수준. 같은 JVM에서 `LotteryEntryService` 직접 호출. 다른 OPEN 추첨에 응모 초당 200건 + 추첨 끝난 응모자 내 응모 조회 초당 200건, Hikari 풀 10. 지연은 예정 시작 시각부터, 낙첨 처리 구간 안의 요청만 집계.

| 모드 | 낙첨 처리 ms | 응모 p50/p95/p99 | 조회 p50/p95/p99 | 오류 |
|---|---|---|---|---|
| 없음 | - | 12.5/21.1/26.6 | 10.3/18.2/21.6 | 0 |
| 30만 한 문장 | 5,060 (3,597~6,389) | 13.5/54.8/120.6 | 11.2/42.8/103.3 | 0 |
| 청크 1,000 | 5,795 (5,632~5,954) | 11.9/19.5/28.7 | 10.0/17.2/21.8 | 0 |
| 청크 5,000 | 6,703 (5,736~8,214) | 9.1/18.3/45.3 | 7.4/14.8/36.5 | 0 |
| 청크 20,000 | 5,663 (4,689~7,219) | 12.7/24.0/48.8 | 10.6/19.4/37.6 | 0 |

- 한 문장 방식은 3회 중 2회에서 p99가 140~187ms(기준 20~34ms).
- 청크 1,000은 3회 모두 기준 범위 안. 5,000·20,000은 3회 중 1회씩 p99 69~94ms로 튐.
- 3회라 청크 크기 사이 순위는 확정하지 않음. 지금 운영값 5,000을 바꿀지는 팀 레포 일이라 이 실험에서 결정하지 않음(후보: 1,000).

## 해석
- 원인: "낙첨 30만 행 갱신이 HOT 0%로 모든 행을 새 페이지에 다시 써 테이블·인덱스 약 2배, WAL 208MB". 숫자는 V0 5회 평균.
- 기각한 안의 근거: 인덱스에서 상태 열 제거는 시간 차이가 회차 편차 안 + 당첨 배정 조회 순차 스캔 회귀(0.81 → 67.5ms, 1회). fillfactor 90은 HOT 약 10%뿐이고 테이블이 처음부터 10% 큼.
- 결과: 추첨 트랜잭션 3,718 → 533ms, 낙첨 처리 중 응모 p95 54.8 → 18.3ms(처리 없음 21.1ms 수준).
- 대가: 낙첨 처리 총시간 3,142 → 5,217ms(66% 증가), 그동안 낙첨자가 "응모 중"으로 보임.

## 재지 않은 것
청크별 시간(재스캔 가설), fillfactor 80·50, 청크 방식 갱신의 HOT·WAL, HTTP 경로 지연, 부분 인덱스 WHERE의 `status` 단독 효과.

## 환경
같은 날, 같은 PC, 측정 전용 컨테이너 postgres:17-alpine(17.11, tmpfs, 기본 설정)에서 전후·변형 모두 측정. 응모 30만(수량 1/2), 좌석 2,000, 예비 1,000. 실행 시간 e1 138초, e23 229초, e4 254초, e3 약 1분.

## 재현
`DRAW_HOT_MEASURE=1 TEST_RESERVATION_DB_URL=jdbc:postgresql://localhost:45435/reservation_test TEST_REDIS_PORT=46379 ./gradlew :reservation-service:test --tests '*LotteryDrawHotMeasureTest.e1*'` (e23*, e3*, e4*). 컨테이너 기동 명령은 `results-raw.md`.
