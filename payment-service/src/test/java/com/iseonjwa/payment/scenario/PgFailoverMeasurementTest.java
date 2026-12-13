package com.iseonjwa.payment.scenario;

import com.iseonjwa.payment.payment.application.PaymentApprovalService;
import com.iseonjwa.payment.payment.domain.PgProvider;
import com.iseonjwa.payment.pg.application.PgFailoverPolicy;
import com.iseonjwa.payment.pg.application.PgFailoverPolicy.Mode;
import com.iseonjwa.payment.pg.application.PgRetryBudget;
import com.iseonjwa.payment.pg.application.PgRetryBudgets;
import com.iseonjwa.payment.pg.infrastructure.MockPgAdapters;
import com.iseonjwa.payment.pg.infrastructure.MockPgProcess;
import com.iseonjwa.payment.support.StubPgClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;

/**
 * 대체 PG 전환과 재시도 예산의 비교 측정(F-a, F-b, F-c). 기본 실행에서는 돌지 않는다.
 *
 * <pre>
 * PG_FAILOVER_MEASURE=true ./gradlew :payment-service:test --tests '*PgFailoverMeasurementTest'
 * </pre>
 *
 * <p>요청은 MockMvc로 결제 승인 API를 직접 부른다(Gateway·네트워크 왕복 없음). 작업자 8개가 각자 100ms 간격으로 요청을 낸다
 * (닫힌 루프, 응답을 받아야 다음 요청). 기본 PG는 실행마다 새로 띄운 Mock PG 프로세스, 대체 PG는 두 번째 Mock PG 프로세스다.
 * 재시도 예산은 운영 기본값(최근 10초 첫 요청의 10%, 창마다 최소 3)이다.
 *
 * <p>원값은 {@code PG_FAILOVER_MEASURE_OUT}(없으면 {@code build/pg-failover-measure})에 실행마다 CSV로 남기고, 요약 한 줄을
 * {@code summary.txt}에 덧붙인다.
 */
@Tag("measure")
@EnabledIfEnvironmentVariable(named = "PG_FAILOVER_MEASURE", matches = "true")
class PgFailoverMeasurementTest extends ScenarioTestBase {
    static final MockPgProcess ALT = MockPgProcess.start();
    private static final int WORKERS = 8;
    private static final long PACE_MILLIS = 100;
    private static final int RUNS = Integer.parseInt(System.getenv().getOrDefault("PG_FAILOVER_MEASURE_RUNS", "3"));
    private static final Path OUT = Path.of(System.getenv().getOrDefault("PG_FAILOVER_MEASURE_OUT",
            "build/pg-failover-measure"));

    @DynamicPropertySource
    static void failover(DynamicPropertyRegistry registry) {
        registry.add("payment.pg.failover.enabled", () -> "true");
        registry.add("payment.pg.failover.alt-base-url", ALT::baseUrl);
    }

    @Autowired
    StubPgClients stub;
    @Autowired
    PaymentApprovalService approvalService;

    @BeforeEach
    void prepare() throws IOException {
        Files.createDirectories(OUT);
    }

    @AfterAll
    static void stopAlt() {
        ALT.close();
    }

    // ----- F-a: 기본 PG 다운 -----

    @Test
    void fa_기본_PG_다운() throws Exception {
        for (var run = 1; run <= RUNS; run++) {
            for (var enabled : List.of(false, true)) {
                var label = "fa-" + (enabled ? "failover-on" : "failover-off") + "-run" + run;
                try (var primary = MockPgProcess.start()) {
                    begin(primary, enabled, Mode.DECISION_TABLE);
                    var killAt = new AtomicLong(-1);
                    var samples = drive(Duration.ofSeconds(20), elapsed -> {
                        if (elapsed >= 5_000 && killAt.compareAndSet(-1, elapsed)) {
                            primary.close();
                            return true;
                        }
                        return false;
                    });
                    var rows = withPayments(samples);
                    var kill = killAt.get();
                    var after = rows.stream().filter(row -> row.sample.startMs >= kill).toList();
                    var firstAlt = rows.stream()
                            .filter(row -> row.sample.endMs >= kill && "APPROVED".equals(row.status)
                                    && "MOCK_ALT".equals(row.provider))
                            .mapToLong(row -> row.sample.endMs).min().orElse(-1);
                    // 다운 뒤 시작한 요청의 응답이 연속 10건 승인인 첫 시점
                    var stable = firstStableApproved(after, 10, Long.MAX_VALUE);
                    var line = ("%s total=%d after=%d successAll=%.3f successAfter=%.3f p50After=%d p95After=%d "
                            + "p99After=%d firstAltApprovedMs=%d stable10Ms=%d reasons=%s statusesAfter=%s")
                            .formatted(label, rows.size(), after.size(), rate(rows), rate(after),
                                    percentile(after, 50), percentile(after, 95), percentile(after, 99),
                                    firstAlt < 0 ? -1 : firstAlt - kill, stable < 0 ? -1 : stable - kill,
                                    countBy(rows, row -> row.reason), countBy(after, row -> row.status + "/" + row.http));
                    finish(label, rows, line);
                }
            }
        }
    }

    // ----- F-b: 응답 유실 -----

    @Test
    void fb_응답_유실_이중_결제() throws Exception {
        for (var run = 1; run <= RUNS; run++) {
            for (var mode : List.of(Mode.NAIVE_SWITCH, Mode.DECISION_TABLE)) {
                var label = "fb-" + mode + "-run" + run;
                try (var primary = MockPgProcess.start()) {
                    begin(primary, true, mode);
                    primary.applyFault("APPROVE", "DROP_RESPONSE", null);
                    var samples = driveCount(40);
                    var immediate = withPayments(samples);
                    primary.applyFault("APPROVE", "NONE", null);
                    recoverUntilIdle();
                    var settled = withPayments(samples);
                    var primaryApproved = approvedOrderIds(primary);
                    var altApproved = approvedOrderIds(ALT);
                    var both = settled.stream().filter(row -> primaryApproved.contains(row.orderId)
                            && altApproved.contains(row.orderId)).count();
                    var line = ("%s requests=%d doublePaid=%d primaryApproved=%d altApproved=%d immediate=%s settled=%s "
                            + "reasons=%s p95=%d")
                            .formatted(label, settled.size(), both, primaryApproved.size(), altApproved.size(),
                                    countBy(immediate, row -> row.status + "/" + row.http),
                                    countBy(settled, row -> row.status + "@" + row.provider),
                                    countBy(settled, row -> row.reason), percentile(immediate, 95));
                    finish(label, settled, line);
                }
            }
        }
    }

    // ----- F-c: 3초 지연(응답 시간 2초 초과) -----

    @Test
    void fc_지연_재시도_증폭() throws Exception {
        for (var run = 1; run <= RUNS; run++) {
            for (var breaker : List.of(true, false)) {
                for (var mode : List.of(Mode.UNBOUNDED_RETRY, Mode.DECISION_TABLE)) {
                    var label = "fc-" + mode + (breaker ? "-cb" : "-nocb") + "-run" + run;
                    try (var primary = MockPgProcess.start()) {
                        begin(primary, true, mode);
                        // Note: 회로가 열리면 두 방식 모두 대체 PG로 바로 가서 재시도 방식의 차이가 가려진다. 차이만 보려고 끈 변형도 잰다
                        if (!breaker) approvalGate.circuitBreaker(PgProvider.MOCK).transitionToDisabledState();
                        primary.applyDelay("APPROVE", 3_000, null);
                        var clearAt = new AtomicLong(-1);
                        var samples = drive(Duration.ofSeconds(35), elapsed -> {
                            if (elapsed >= 15_000 && clearAt.compareAndSet(-1, elapsed)) {
                                primary.applyFault("APPROVE", "NONE", null);
                                return true;
                            }
                            return false;
                        });
                        var rows = withPayments(samples);
                        var clear = clearAt.get();
                        var during = rows.stream().filter(row -> row.sample.startMs < clear).toList();
                        var calls = primaryCalls(primary, during);
                        var after = rows.stream().filter(row -> row.sample.endMs >= clear).toList();
                        // 해제 뒤 응답이 연속 10건 '빠른(500ms 미만) 승인'이 되는 첫 시점과, 그중 기본 PG가 처리한 연속 10건의 첫 시점
                        var stable = firstStableApproved(after, 10, 500);
                        var stablePrimary = firstStable(after, 10, row -> "APPROVED".equals(row.status)
                                && "MOCK".equals(row.provider) && row.sample.latencyMs() < 500);
                        var line = ("%s duringRequests=%d primaryApprove=%d primaryLookup=%d primaryCancel=%d "
                                + "callsPerRequest=%.2f approvePerRequest=%.2f p50During=%d p95During=%d stable10Ms=%d "
                                + "stablePrimary10Ms=%d duringStatuses=%s reasons=%s")
                                .formatted(label, during.size(), calls[0], calls[1], calls[2],
                                        (calls[0] + calls[1] + calls[2]) / (double) Math.max(1, during.size()),
                                        calls[0] / (double) Math.max(1, during.size()), percentile(during, 50),
                                        percentile(during, 95), stable < 0 ? -1 : stable - clear,
                                        stablePrimary < 0 ? -1 : stablePrimary - clear,
                                        countBy(during, row -> row.status + "@" + row.provider + "/" + row.http),
                                        countBy(rows, row -> row.reason));
                        finish(label, rows, line);
                    }
                }
            }
        }
    }

    // ----- 실행 준비와 부하 -----

    private void begin(MockPgProcess primary, boolean enabled, Mode mode) {
        stub.reset();
        stub.route(PgProvider.MOCK, MockPgAdapters.at(primary.baseUrl()));
        stub.route(PgProvider.MOCK_ALT, MockPgAdapters.at(ALT.baseUrl()));
        ALT.ledger().reset();
        approvalGate.circuitBreaker(PgProvider.MOCK).reset();
        approvalGate.circuitBreaker(PgProvider.MOCK_ALT).reset();
        recoveryGate.circuitBreaker().reset();
        // 실행마다 정책과 예산(창 상태)을 새로 둔다. 예산은 운영 기본값이다
        var target = AopTestUtils.getUltimateTargetObject(approvalService);
        ReflectionTestUtils.setField(target, "failover",
                new PgFailoverPolicy(enabled, mode, Duration.ofMillis(100), 3));
        ReflectionTestUtils.setField(target, "budgets", new PgRetryBudgets(provider ->
                new PgRetryBudget(0.1, Duration.ofSeconds(10), 3, System::currentTimeMillis)));
    }

    private void finish(String label, List<Row> rows, String line) throws IOException {
        var csv = new StringBuilder("reservation,startMs,endMs,latencyMs,http,status,provider,reason\n");
        rows.stream().sorted(Comparator.comparingLong(row -> row.sample.startMs)).forEach(row -> csv.append(
                "%d,%d,%d,%d,%d,%s,%s,%s%n".formatted(row.sample.reservation, row.sample.startMs, row.sample.endMs,
                        row.sample.latencyMs(), row.http, row.status, row.provider, row.reason)));
        Files.writeString(OUT.resolve(label + ".csv"), csv);
        Files.writeString(OUT.resolve("summary.txt"), line + System.lineSeparator(),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        System.out.println("[measure] " + line);
        cleanUpScenarioData();
        stub.reset();
    }

    /** 작업자 8개가 {@code duration} 동안 요청을 낸다. {@code event}는 경과 ms를 받아 장애를 바꾼다(한 번만 true). */
    private List<Sample> drive(Duration duration, LongPredicate event) throws Exception {
        var samples = new ConcurrentLinkedQueue<Sample>();
        var origin = System.nanoTime();
        var end = origin + duration.toNanos();
        try (var pool = Executors.newFixedThreadPool(WORKERS + 1)) {
            for (var worker = 0; worker < WORKERS; worker++) {
                pool.submit(() -> {
                    var next = System.nanoTime();
                    while (System.nanoTime() < end) {
                        samples.add(once(origin));
                        next += TimeUnit.MILLISECONDS.toNanos(PACE_MILLIS);
                        var wait = next - System.nanoTime();
                        if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                    }
                    return null;
                });
            }
            pool.submit(() -> {
                while (System.nanoTime() < end) {
                    event.test(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - origin));
                    TimeUnit.MILLISECONDS.sleep(20);
                }
                return null;
            });
            pool.shutdown();
            if (!pool.awaitTermination(duration.toSeconds() + 120, TimeUnit.SECONDS)) {
                throw new IllegalStateException("부하가 시한 안에 끝나지 않았다");
            }
        }
        return new ArrayList<>(samples);
    }

    /** 작업자 8개가 합쳐 {@code count}건을 낸다. */
    private List<Sample> driveCount(int count) throws Exception {
        var samples = new ConcurrentLinkedQueue<Sample>();
        var origin = System.nanoTime();
        var remaining = new AtomicLong(count);
        try (var pool = Executors.newFixedThreadPool(WORKERS)) {
            for (var worker = 0; worker < WORKERS; worker++) {
                pool.submit(() -> {
                    while (remaining.getAndDecrement() > 0) samples.add(once(origin));
                    return null;
                });
            }
            pool.shutdown();
            if (!pool.awaitTermination(300, TimeUnit.SECONDS)) throw new IllegalStateException("부하가 끝나지 않았다");
        }
        return new ArrayList<>(samples);
    }

    private Sample once(long origin) {
        var reservation = newReservation();
        var start = System.nanoTime();
        int http;
        try {
            http = approve(reservation, UUID.randomUUID()).status();
        } catch (Exception exception) {
            http = -1;
        }
        var finish = System.nanoTime();
        return new Sample(reservation, TimeUnit.NANOSECONDS.toMillis(start - origin),
                TimeUnit.NANOSECONDS.toMillis(finish - origin), http);
    }

    // ----- 결과 모으기 -----

    private List<Row> withPayments(List<Sample> samples) {
        Map<Long, Map<String, Object>> payments = new HashMap<>();
        for (var row : jdbc.queryForList("SELECT reservation_id, status, pg_provider, pg_failover_reason, pg_order_id "
                + "FROM payments WHERE reservation_id BETWEEN ? AND ?", FIRST_RESERVATION, LAST_RESERVATION)) {
            payments.put(((Number) row.get("reservation_id")).longValue(), row);
        }
        var rows = new ArrayList<Row>();
        for (var sample : samples) {
            var payment = payments.get(sample.reservation);
            rows.add(new Row(sample, sample.http,
                    payment == null ? "NONE" : String.valueOf(payment.get("status")),
                    payment == null ? "-" : String.valueOf(payment.get("pg_provider")),
                    payment == null ? "-" : String.valueOf(payment.get("pg_failover_reason")),
                    payment == null ? null : String.valueOf(payment.get("pg_order_id"))));
        }
        return rows;
    }

    private static java.util.Set<String> approvedOrderIds(MockPgProcess pg) {
        var ids = new java.util.HashSet<String>();
        pg.ledger().approvedOrders().forEach(order -> ids.add(order.orderId()));
        return ids;
    }

    // 기본 PG가 받은 호출 수 {승인, 조회, 취소}. 대체 PG로 처음부터 간 주문은 기본 원장에 없다
    private static long[] primaryCalls(MockPgProcess primary, List<Row> rows) {
        var calls = new long[3];
        for (var row : rows) {
            if (row.orderId == null) continue;
            primary.ledger().payment(row.orderId).ifPresent(order -> {
                calls[0] += order.approveCalls();
                calls[1] += order.lookupCalls();
                calls[2] += order.cancelCalls();
            });
        }
        return calls;
    }

    private static double rate(List<Row> rows) {
        return rows.isEmpty() ? 0 : rows.stream().filter(row -> "APPROVED".equals(row.status)).count() / (double) rows.size();
    }

    private static long percentile(List<Row> rows, int p) {
        if (rows.isEmpty()) return -1;
        var latencies = rows.stream().map(row -> row.sample.latencyMs()).sorted().toList();
        var index = (int) Math.ceil(p / 100.0 * latencies.size()) - 1;
        return latencies.get(Math.max(0, index));
    }

    private static long firstStableApproved(List<Row> rows, int streak, long maxLatencyMs) {
        return firstStable(rows, streak, row -> "APPROVED".equals(row.status) && row.sample.latencyMs() < maxLatencyMs);
    }

    // 응답이 끝난 순서로 볼 때 조건을 만족하는 응답이 streak건 이어진 구간의 첫 응답 시각
    private static long firstStable(List<Row> rows, int streak, java.util.function.Predicate<Row> ok) {
        var ordered = rows.stream().sorted(Comparator.comparingLong(row -> row.sample.endMs)).toList();
        var run = 0;
        for (var i = 0; i < ordered.size(); i++) {
            run = ok.test(ordered.get(i)) ? run + 1 : 0;
            if (run == streak) return ordered.get(i - streak + 1).sample.endMs;
        }
        return -1;
    }

    private static Map<String, Long> countBy(List<Row> rows, java.util.function.Function<Row, String> key) {
        var counts = new java.util.TreeMap<String, Long>();
        rows.forEach(row -> counts.merge(String.valueOf(key.apply(row)), 1L, Long::sum));
        return Collections.unmodifiableMap(counts);
    }

    private record Sample(long reservation, long startMs, long endMs, int http) {
        long latencyMs() {
            return endMs - startMs;
        }
    }

    private record Row(Sample sample, int http, String status, String provider, String reason, String orderId) {
    }
}
