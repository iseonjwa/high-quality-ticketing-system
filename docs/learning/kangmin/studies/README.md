# kangmin 개인 실험 기록

프로젝트 종료 뒤(2026-12-07~12-11) 개인 PC에서 한 재현·비교 실험이다. 측정 스크립트와 하네스는 강민의 요청으로 AI가 작성했고, 강민이 결과를 검토했다. 숫자는 모두 로컬 Docker 환경의 값이라 배포 서버 측정과 섞지 않는다.

`src/main`을 바꿔야 켜지는 비교용 변형(Redis 공연 상세 캐시, 응모 Redis 락)은 저장소에 올리지 않았다. 운영에 반영하지 않은 변형이라 각 기록에 "비교용 변형, 운영 반영 안 함"으로만 남겼다.

| 날짜 | 주제 | 질문 | 기록 |
|---|---|---|---|
| 2026-12-09 | Gateway OOM | Gateway 메모리 한도 768MiB에서 동시 요청 상한(`#497`)과 벌크헤드 거절 제외(`#487`)가 OOM과 차단기 열림을 막는가 | [gateway-oom](gateway-oom/README.md) |
| 2026-12-09 | 공연 상세 캐시 | 캐시 없음, Redis 공유 캐시, 로컬 캐시 + single-flight 중 무엇이 맞나. 만료 순간 몰림에서 어떻게 다른가 | [cache-choice](cache-choice/README.md) |
| 2026-12-09 | 응모 동시성 제어 | 추첨 응모에 Redis 분산 락이 필요한가, DB 조건부 INSERT + UNIQUE로 충분한가 | [entry-lock](entry-lock/README.md) |
| 2026-12-09 | 추첨 낙첨 갱신 | 낙첨 30만 행 갱신은 왜 느린가(HOT), 청크 분리는 다른 요청의 꼬리 지연을 막는가 | [draw-hot](draw-hot/README.md) |
| 2026-12-07 | 결제 대체 PG 전환 | 기본 PG 장애 때 언제 대체 PG로 넘겨도 이중 결제가 없나, 재시도는 지연 장애에서 무엇을 늘리나(코드는 `ISE-319`) | [pg-failover](pg-failover/README.md) |

- 자동 배정 쏠림 비교(12/11)에서 쓴 O1 시나리오의 `HOT_RATIO` 환경 변수는 `loadtest/k6/README.md`에 있다.
