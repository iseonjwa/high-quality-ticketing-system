# youngeun 학습 노트

질문 노트는 `qna/YYYY-MM-DD-<slug>.md`, 하루 정리는 `daily/YYYY-MM-DD.md`에 쓴다. 최신이 위로 온다.

## 질문 노트

| 날짜 | 질문 | 노트 |
|---|---|---|
| 2026-12-10 | 입장 토큰 정리 측정에 비동기 이벤트 리스너(@Async) 방식도 넣어야 하는가 | [qna/2026-12-10-measure-async-listener-too.md](qna/2026-12-10-measure-async-listener-too.md) |
| 2026-12-10 | 두 구현의 성능을 비교할 때 측정은 몇 번 해야 믿을 만한가 | [qna/2026-12-10-how-many-measurement-runs.md](qna/2026-12-10-how-many-measurement-runs.md) |
| 2026-12-10 | 커밋 뒤 리스너는 왜 DB 커넥션을 쥔 채 실행되는가 | [qna/2026-12-10-after-commit-listener-holds-connection.md](qna/2026-12-10-after-commit-listener-holds-connection.md) |
| 2026-12-09 | JPQL은 왜 쓰기 지연 저장소에 쌓이지 않고 바로 DB로 가나 | [qna/2026-12-09-why-jpql-runs-immediately.md](qna/2026-12-09-why-jpql-runs-immediately.md) |
| 2026-12-09 | 준영속 상태에서 지연 로딩하면 무슨 오류가 나나 | [qna/2026-12-09-detached-lazy-loading-error.md](qna/2026-12-09-detached-lazy-loading-error.md) |
| 2026-12-09 | persist 뒤에 필드를 바꾸면 INSERT 하나인가, INSERT와 UPDATE 둘인가 | [qna/2026-12-09-persist-then-modify-insert-update.md](qna/2026-12-09-persist-then-modify-insert-update.md) |
| 2026-12-09 | GitHub CLI와 Linear 커넥터는 어떻게 다른가 | [qna/2026-12-09-github-cli-vs-linear-connector.md](qna/2026-12-09-github-cli-vs-linear-connector.md) |
| 2026-12-09 | 입장 명단 방식과 누적 카운터 방식은 무엇이 다르고 각각 장단점은 무엇인가 | [qna/2026-12-09-admission-list-vs-cumulative-counter.md](qna/2026-12-09-admission-list-vs-cumulative-counter.md) |
| 2026-12-09 | 서버를 여러 대 띄우지 않고 "같은 초에 입장 처리를 한 번만 한다"를 어떻게 테스트로 확인했나 | [qna/2026-12-09-multi-instance-admit-test-without-servers.md](qna/2026-12-09-multi-instance-admit-test-without-servers.md) |
| 2026-12-09 | 토큰을 한 번만 주려면 waiting에서 빼기만 해도 되는데 왜 issued를 두었나, 명단 방식이면 issued가 필요 없나 | [qna/2026-12-09-why-issued-record-for-entry-token.md](qna/2026-12-09-why-issued-record-for-entry-token.md) |
| 2026-12-08 | 대기열에 가상 스레드를 써 볼 만한가 | [qna/2026-12-08-virtual-threads-for-queue.md](qna/2026-12-08-virtual-threads-for-queue.md) |
| 2026-12-08 | EntityManager란 무엇인가, 커넥션을 붙잡는 역할인가 | [qna/2026-12-08-what-is-entity-manager.md](qna/2026-12-08-what-is-entity-manager.md) |
| 2026-12-08 | persistence.xml은 언제 만들어야 하나 | [qna/2026-12-08-persistence-xml-when-needed.md](qna/2026-12-08-persistence-xml-when-needed.md) |
| 2026-12-08 | H2를 메모리에서, DB를 따로 띄우지 않고 실행한다는 것은 무슨 뜻인가 | [qna/2026-12-08-h2-in-memory-embedded.md](qna/2026-12-08-h2-in-memory-embedded.md) |
| 2026-12-08 | JPA가 SQL을 모았다가 한 번에 보내면 무엇이 좋은가 | [qna/2026-12-08-jpa-write-behind-benefit.md](qna/2026-12-08-jpa-write-behind-benefit.md) |
| 2026-12-07 | Spring Data란 무엇인가 | [qna/2026-12-07-what-is-spring-data.md](qna/2026-12-07-what-is-spring-data.md) |
| 2026-12-07 (12-08 보강) | JPA 이전에는 조회 결과로 객체를 직접 조립해야 했나, MyBatis와 JdbcTemplate에서도 그랬나 | [qna/2026-12-07-object-assembly-before-jpa.md](qna/2026-12-07-object-assembly-before-jpa.md) |
| 2026-12-02 | 프레임워크란 무엇인가 | [qna/2026-12-02-what-is-framework.md](qna/2026-12-02-what-is-framework.md) |
| 2026-12-02 | 모노레포의 반대는 무엇이고 둘의 장단점은 | [qna/2026-12-02-monorepo-vs-polyrepo.md](qna/2026-12-02-monorepo-vs-polyrepo.md) |
| 2026-12-02 | Gradle 모듈이란 무엇인가 | [qna/2026-12-02-what-is-gradle-module.md](qna/2026-12-02-what-is-gradle-module.md) |
| 2026-11-29 | 대기열은 왜 DB가 아니라 Redis에 두었나 | [qna/2026-11-29-why-queue-on-redis-not-db.md](qna/2026-11-29-why-queue-on-redis-not-db.md) |
| 2026-11-28 | Redis Lua의 "끼어들기 없음"은 원자성인가 격리성인가 | [qna/2026-11-28-lua-atomicity-vs-isolation.md](qna/2026-11-28-lua-atomicity-vs-isolation.md) |
| 2026-11-28 | 2PC는 보통 직접 구현하나, 라이브러리를 쓰나 | [qna/2026-11-28-2pc-implementation-libraries.md](qna/2026-11-28-2pc-implementation-libraries.md) |
| 2026-11-26 | 2PC에서 commit 단계 중 한쪽만 실패하면 이미 commit한 쪽을 되돌릴 수 있나 | [qna/2026-11-26-2pc-commit-phase-failure.md](qna/2026-11-26-2pc-commit-phase-failure.md) |
| 2026-11-26 | Choreography 방식 SAGA는 보통 동기식인가 비동기식인가 | [qna/2026-11-26-choreography-saga-sync-or-async.md](qna/2026-11-26-choreography-saga-sync-or-async.md) |
| 2026-11-25 | 4계층은 3계층에 인프라 계층을 더한 것인가, 원래 4계층에서 기술 부분을 인프라로 넘긴 것인가 | [qna/2026-11-25-three-layer-to-four-layer.md](qna/2026-11-25-three-layer-to-four-layer.md) |
| 2026-11-25 | 왜 도메인은 인프라스트럭처 계층에 의존하면 안 되나 | [qna/2026-11-25-why-domain-must-not-depend-on-infrastructure.md](qna/2026-11-25-why-domain-must-not-depend-on-infrastructure.md) |
| 2026-11-25 | 도메인이 갖고 있는 비즈니스 규칙이란 무엇인가 | [qna/2026-11-25-domain-business-rules.md](qna/2026-11-25-domain-business-rules.md) |
| 2026-11-25 | 좌석 선점을 Kafka 비동기(접수형)로 처리하면 사용자는 응답을 언제 받나 | [qna/2026-11-25-async-seat-hold-when-user-gets-response.md](qna/2026-11-25-async-seat-hold-when-user-gets-response.md) |
| 2026-11-19 | API를 직접 쏘는 사람이 프론트 사용자보다 대기열에 앞서는 문제는 어떻게 푸나, 사람 반응 시간만큼 늦는다는 것은 무슨 뜻인가 | [qna/2026-11-19-direct-api-vs-frontend-queue-order.md](qna/2026-11-19-direct-api-vs-frontend-queue-order.md) |
| 2026-11-15 | 대기열 Lua의 결과 이름(WAITING·READY·ADMITTED)은 무엇을 기준으로 붙이고, 토큰 API의 TOKEN_ISSUED는 왜 READY가 아닌가 | [qna/2026-11-15-queue-lua-outcome-names.md](qna/2026-11-15-queue-lua-outcome-names.md) |
| 2026-11-14 | Git의 작업 트리는 무엇이고, 변경이 없는데 git status에 수정으로 나오는 이유는 무엇인가 | [qna/2026-11-14-git-working-tree-and-crlf.md](qna/2026-11-14-git-working-tree-and-crlf.md) |
| 2026-11-10 | 대기열 폴링 수는 왜 계산값보다 많이 나오고, 폴링 간격은 어떻게 확인하는가 | [qna/2026-11-10-queue-poll-rate-and-interval.md](qna/2026-11-10-queue-poll-rate-and-interval.md) |
| 2026-11-09 | AI 에이전트로 부하 테스트를 돌릴 때 토큰은 어디에 얼마나 드는가 | [qna/2026-11-09-agent-token-usage-in-load-test.md](qna/2026-11-09-agent-token-usage-in-load-test.md) |
| 2026-11-09 | k6에서 요청량 기준과 VU 기준은 무엇이 다르고, 오픈 순간 몰림은 어떻게 재현하는가 | [qna/2026-11-09-k6-arrival-rate-and-burst.md](qna/2026-11-09-k6-arrival-rate-and-burst.md) |
| 2026-11-09 (12-01 보강) | 한 번 구매한 사용자의 입장 토큰을 어떻게 무효화하는가 | [qna/2026-11-09-one-time-entry-token.md](qna/2026-11-09-one-time-entry-token.md) |
| 2026-10-26 (12-09 보강) | Redis Sorted Set의 ZRANK는 시간 복잡도가 어떻게 되는가, ZCOUNT·앱 뺄셈과 비교하면 | [qna/2026-10-26-redis-zrank-time-complexity.md](qna/2026-10-26-redis-zrank-time-complexity.md) |
