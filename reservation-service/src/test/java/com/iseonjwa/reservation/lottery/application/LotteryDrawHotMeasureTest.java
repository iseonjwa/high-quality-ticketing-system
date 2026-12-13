package com.iseonjwa.reservation.lottery.application;

import com.iseonjwa.reservation.lottery.domain.entity.LotteryEntryStatus;
import com.iseonjwa.reservation.lottery.domain.policy.DrawEntrant;
import com.iseonjwa.reservation.lottery.domain.policy.DrawRanker;
import com.iseonjwa.reservation.lottery.domain.policy.SeatAllocator;
import com.iseonjwa.reservation.lottery.domain.repository.LotteryEntryRepository;
import com.iseonjwa.reservation.lottery.domain.repository.LotteryEntryRepository.DrawResult;
import com.iseonjwa.reservation.lottery.domain.repository.LotteryRepository;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * E2 측정 전용(study/draw-hot 로컬 브랜치에만 둔다). 추첨 낙첨 갱신의 전후 비교와 원인 분해를 잰다.
 * 회차마다 Flyway clean + migrate로 테이블을 새로 만들어 앞 회차의 죽은 행이 남지 않게 한다.
 * 실행: DRAW_HOT_MEASURE=1, TEST_RESERVATION_DB_URL, TEST_REDIS_PORT를 주고 테스트 메서드 하나씩 실행한다.
 */
@SpringBootTest(properties = {"spring.config.import=", "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false", "lottery.scheduler.enabled=false", "spring.flyway.clean-disabled=false"})
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DRAW_HOT_MEASURE", matches = "1")
class LotteryDrawHotMeasureTest {

    private static final int ENTRIES = 300_000;
    private static final int SEATS = 2_000;
    private static final int WAITLIST = 1_000;
    private static final int USER_BASE = 1_000_000;
    private static final Path OUT = Path.of("..", "study-results", "draw-hot-1209", "raw");

    // #751 직전 markRemainingLost와 같은 문장
    private static final String OLD_LOST_SQL = "UPDATE lottery_entries SET status = 'LOST', updated_at = now()"
            + " WHERE lottery_id = ? AND status = 'ENTERED'";
    // 지금 main의 markLostChunk와 같은 문장
    private static final String CHUNK_LOST_SQL = "UPDATE lottery_entries SET status = 'LOST', updated_at = now()"
            + " WHERE id IN (SELECT id FROM lottery_entries WHERE lottery_id = ? AND status = 'ENTERED'"
            + " LIMIT ? FOR UPDATE SKIP LOCKED)";

    @Autowired LotteryDrawService drawService;
    @Autowired LotteryEntryService entryService;
    @Autowired LotteryRepository lotteryRepository;
    @Autowired LotteryEntryRepository entryRepository;
    @Autowired LotterySeatPort seatPort;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired Flyway flyway;

    // ---------------------------------------------------------------- 1. 전후 재측정

    @Test
    void e1_전후_재측정() throws Exception {
        String file = "e1-before-after.csv";
        header(file, "round,mode,entries,draw_tx_ms,lost_ms,total_ms,lost_rows,entered_left");
        for (int round = 1; round <= 5; round++) {
            List<String> order = round % 2 == 1 ? List.of("before", "after") : List.of("after", "before");
            for (String mode : order) {
                freshDb("V0");
                Long lotteryId = seedClosedLottery();
                prepare();
                long t0 = System.nanoTime();
                long[] lostNs = new long[2];
                int[] lostRows = new int[1];
                long t1;
                long t2;
                if (mode.equals("before")) {
                    tx.executeWithoutResult(status -> {
                        drawStepsWithoutLost(lotteryId);
                        lostNs[0] = System.nanoTime();
                        lostRows[0] = jdbc.update(OLD_LOST_SQL, lotteryId);
                        lostNs[1] = System.nanoTime();
                    });
                    t1 = System.nanoTime();
                    t2 = t1;
                } else {
                    drawService.draw(lotteryId);
                    t1 = System.nanoTime();
                    lostNs[0] = t1;
                    lostRows[0] = drawService.settleLost(lotteryId);
                    t2 = System.nanoTime();
                    lostNs[1] = t2;
                }
                long left = countStatus(lotteryId, "ENTERED");
                String line = String.join(",", String.valueOf(round), mode, String.valueOf(ENTRIES),
                        ms(t0, t1), ms(lostNs[0], lostNs[1]), ms(t0, t2), String.valueOf(lostRows[0]),
                        String.valueOf(left));
                append(file, line);
            }
        }
    }

    // ---------------------------------------------------------------- 2·3. 원인 분해와 인덱스 변형

    @Test
    void e23_원인_분해와_인덱스_변형() throws Exception {
        String file = "e23-variants.csv";
        header(file, "round,variant,method,rows,update_ms,n_tup_upd,n_tup_hot_upd,hot_pct,n_dead_tup,"
                + "wal_bytes,wal_records,wal_fpi,heap_before,heap_after,index_before,index_after,index_detail");
        List<String> variants = List.of("V0", "V1a", "V1", "V2F90");
        for (int round = 1; round <= 5; round++) {
            List<String> order = new ArrayList<>(variants);
            Collections.rotate(order, round - 1);
            for (String variant : order) {
                for (String method : List.of("single")) {
                    freshDb(variant);
                    Long lotteryId = seedClosedLottery();
                    prepare();
                    drawService.draw(lotteryId);
                    try (Connection c = dataSource.getConnection()) {
                        c.setAutoCommit(true);
                        exec(c, "CHECKPOINT");
                        Snap before = snap(c);
                        long t0 = System.nanoTime();
                        long rows = method.equals("single") ? singleUpdate(c, lotteryId) : chunkUpdate(c, lotteryId, 5_000);
                        long t1 = System.nanoTime();
                        String walBytes = walDiff(c, before.lsn);
                        Snap after = snapAfterFlush(c);
                        long upd = after.upd - before.upd;
                        long hot = after.hot - before.hot;
                        if (upd != rows) {
                            System.out.printf("[E2][WARN] n_tup_upd 차이(%d)가 갱신 행 수(%d)와 다르다%n", upd, rows);
                        }
                        StringBuilder detail = new StringBuilder();
                        for (var e : after.indexes.entrySet()) {
                            long b = before.indexes.getOrDefault(e.getKey(), 0L);
                            detail.append(e.getKey()).append('=').append(b).append("->").append(e.getValue()).append(';');
                        }
                        append(file, String.join(",", String.valueOf(round), variant, method, String.valueOf(rows),
                                ms(t0, t1), String.valueOf(upd), String.valueOf(hot),
                                String.format("%.2f", upd == 0 ? 0.0 : 100.0 * hot / upd),
                                String.valueOf(after.dead - before.dead), walBytes,
                                String.valueOf(after.walRecords - before.walRecords),
                                String.valueOf(after.walFpi - before.walFpi),
                                String.valueOf(before.heap), String.valueOf(after.heap),
                                String.valueOf(sum(before.indexes)), String.valueOf(sum(after.indexes)),
                                detail.toString()));
                    }
                }
            }
        }
    }

    @Test
    void e3_실행계획_비교() throws Exception {
        for (String variant : List.of("V0", "V1")) {
            freshDb(variant);
            Long lotteryId = seedClosedLottery();
            prepare();
            drawService.draw(lotteryId);
            exec("ANALYZE lottery_entries");
            StringBuilder out = new StringBuilder();
            out.append("# ").append(variant).append(" 인덱스\n");
            for (Map<String, Object> row : jdbc.queryForList(
                    "SELECT indexdef FROM pg_indexes WHERE tablename = 'lottery_entries' ORDER BY indexname")) {
                out.append(row.get("indexdef")).append('\n');
            }
            explainAll(out, "a. 추첨 직후(낙첨 처리 전, ENTERED 약 29.7만)", lotteryId);
            drawService.settleLost(lotteryId);
            exec("ANALYZE lottery_entries");
            explainAll(out, "b. 낙첨 처리 뒤(ENTERED 0)", lotteryId);
            Files.createDirectories(OUT);
            Files.writeString(OUT.resolve("e3-explain-" + variant + ".txt"), out.toString(), StandardCharsets.UTF_8);
        }
    }

    // ---------------------------------------------------------------- 4. 청크 크기별 다른 요청 영향

    @Test
    void e4_청크_크기별_동시_요청_지연() throws Exception {
        String file = "e4-chunk-load.csv";
        header(file, "round,mode,settle_ms,settled_rows,window_ms,kind,sent,errors,p50_ms,p95_ms,p99_ms,max_ms,pool_size");
        List<String> modes = List.of("none", "chunk1000", "chunk5000", "chunk20000", "single");
        int poolSize = dataSource instanceof HikariDataSource h ? h.getMaximumPoolSize() : -1;
        for (int round = 1; round <= 3; round++) {
            List<String> order = new ArrayList<>(modes);
            Collections.rotate(order, round - 1);
            for (String mode : order) {
                freshDb("V0");
                Long drawnLottery = seedClosedLottery();
                Long openLottery = seedLottery("OPEN", "now() - interval '1 hour'", "now() + interval '1 hour'",
                        "now() + interval '2 hour'", 0);
                prepare();
                drawService.draw(drawnLottery);
                exec("CHECKPOINT");

                List<long[]> enterLat = Collections.synchronizedList(new ArrayList<>());
                List<long[]> lookupLat = Collections.synchronizedList(new ArrayList<>());
                ExecutorService workers = Executors.newFixedThreadPool(64);
                ScheduledExecutorService ticker = Executors.newScheduledThreadPool(2);
                AtomicLong seq = new AtomicLong();
                long periodNs = 5_000_000L; // 초당 200건
                long start = System.nanoTime() + 50_000_000L;
                ticker.scheduleAtFixedRate(() -> {
                    long i = seq.getAndIncrement();
                    long intended = start + i * periodNs;
                    workers.submit(() -> timed(enterLat, intended, () -> entryService.enter(
                            5_000_000L + i, UUID.randomUUID(), openLottery, 1)));
                    workers.submit(() -> timed(lookupLat, intended, () -> entryService.myEntry(
                            (long) USER_BASE + ThreadLocalRandom.current().nextInt(1, ENTRIES + 1), drawnLottery)));
                }, start - System.nanoTime(), periodNs, TimeUnit.NANOSECONDS);

                Thread.sleep(1_050);
                long s0 = System.nanoTime();
                long settled = settle(mode, drawnLottery);
                if (mode.equals("none")) {
                    Thread.sleep(3_000);
                }
                long s1 = System.nanoTime();
                Thread.sleep(500);
                ticker.shutdownNow();
                workers.shutdown();
                workers.awaitTermination(60, TimeUnit.SECONDS);

                String common = round + "," + mode + "," + (mode.equals("none") ? "0" : ms(s0, s1)) + "," + settled
                        + "," + ms(s0, s1);
                append(file, common + "," + stats("enter", enterLat, s0, s1) + "," + poolSize);
                append(file, common + "," + stats("my_entry", lookupLat, s0, s1) + "," + poolSize);
            }
        }
    }

    private long settle(String mode, Long lotteryId) {
        return switch (mode) {
            case "none" -> 0;
            case "single" -> tx.execute(status -> jdbc.update(OLD_LOST_SQL, lotteryId));
            default -> {
                // LotteryDrawService.settleLost와 같은 반복이다. 청크 크기만 바꾼다
                int chunk = Integer.parseInt(mode.substring("chunk".length()));
                long total = 0;
                int updated;
                do {
                    updated = tx.execute(status -> entryRepository.markLostChunk(lotteryId, chunk));
                    total += updated;
                } while (updated == chunk);
                yield total;
            }
        };
    }

    private static void timed(List<long[]> sink, long intended, Runnable call) {
        long ok = 1;
        try {
            call.run();
        } catch (RuntimeException e) {
            ok = 0;
        }
        sink.add(new long[]{intended, System.nanoTime(), ok});
    }

    private static String stats(String kind, List<long[]> samples, long from, long to) {
        List<Long> lat = new ArrayList<>();
        int errors = 0;
        synchronized (samples) {
            for (long[] s : samples) {
                if (s[0] < from || s[0] > to) {
                    continue;
                }
                if (s[2] == 0) {
                    errors++;
                }
                lat.add(s[1] - s[0]);
            }
        }
        Collections.sort(lat);
        return String.join(",", kind, String.valueOf(lat.size()), String.valueOf(errors),
                pct(lat, 50), pct(lat, 95), pct(lat, 99), lat.isEmpty() ? "-" : fmt(lat.get(lat.size() - 1)));
    }

    private static String pct(List<Long> sorted, int p) {
        if (sorted.isEmpty()) {
            return "-";
        }
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return fmt(sorted.get(Math.max(0, idx)));
    }

    private static String fmt(long ns) {
        return String.format("%.2f", ns / 1_000_000.0);
    }

    // ---------------------------------------------------------------- 준비

    private void freshDb(String variant) {
        flyway.clean();
        flyway.migrate();
        List<String> ddl = new ArrayList<>();
        boolean replaceStatusIndex = variant.startsWith("V1") || variant.startsWith("V2");
        boolean replaceWonIndex = variant.equals("V1") || variant.startsWith("V2");
        if (replaceStatusIndex) {
            ddl.add("DROP INDEX idx_lottery_entries_lottery_status_draw_rank");
            ddl.add("CREATE INDEX idx_lottery_entries_lottery_draw_rank ON lottery_entries (lottery_id, draw_rank)"
                    + " WHERE draw_rank IS NOT NULL");
        }
        if (replaceWonIndex) {
            ddl.add("DROP INDEX idx_lottery_entries_won_unassigned");
            ddl.add("CREATE INDEX idx_lottery_entries_ranked_unassigned ON lottery_entries (lottery_id)"
                    + " WHERE draw_rank IS NOT NULL AND reservation_id IS NULL");
        }
        if (variant.contains("F")) {
            ddl.add("ALTER TABLE lottery_entries SET (fillfactor = " + variant.substring(variant.indexOf('F') + 1) + ")");
        }
        ddl.add("ALTER TABLE lottery_entries SET (autovacuum_enabled = false)");
        ddl.forEach(jdbc::execute);
    }

    private Long seedClosedLottery() {
        Long lotteryId = seedLottery("CLOSED", "now() - interval '2 hour'", "now() - interval '1 minute'", "now()",
                ENTRIES);
        return lotteryId;
    }

    private Long seedLottery(String status, String entryStart, String entryEnd, String drawAt, int entries) {
        Long concertId = jdbc.queryForObject("INSERT INTO concerts (title, version, created_at, updated_at)"
                + " VALUES ('E2 측정', 0, now(), now()) RETURNING id", Long.class);
        Long venueId = jdbc.queryForObject("INSERT INTO venues (name, created_at, updated_at)"
                + " VALUES ('E2 측정', now(), now()) RETURNING id", Long.class);
        Long scheduleId = jdbc.queryForObject("INSERT INTO schedules (concert_id, venue_id, starts_at, open_at,"
                + " version, created_at, updated_at) VALUES (?, ?, now() + interval '30 day',"
                + " now() + interval '10 day', 0, now(), now()) RETURNING id", Long.class, concertId, venueId);
        jdbc.update("INSERT INTO venue_seats (venue_id, section, row_no, seat_no, grade, created_at, updated_at)"
                + " SELECT ?, 'S' || ?, 1 + (g - 1) / 50, 1 + (g - 1) % 50, 'S', now(), now()"
                + " FROM generate_series(1, ?) g", venueId, scheduleId, SEATS);
        jdbc.update("INSERT INTO schedule_seats (schedule_id, venue_seat_id, section, grade, price, status,"
                + " created_at, updated_at) SELECT ?, vs.id, vs.section, 'LOTTERY', 121000, 'AVAILABLE', now(), now()"
                + " FROM venue_seats vs WHERE vs.venue_id = ? AND vs.section = 'S' || ? ORDER BY vs.id",
                scheduleId, venueId, scheduleId);
        Long lotteryId = jdbc.queryForObject("INSERT INTO lotteries (schedule_id, source_grade, seat_count,"
                + " waitlist_count, max_per_entry, entry_start_at, entry_end_at, draw_at, seed, status, created_at,"
                + " updated_at) VALUES (?, 'S', ?, ?, 2, " + entryStart + ", " + entryEnd + ", " + drawAt
                + ", ?, ?, now(), now()) RETURNING id",
                Long.class, scheduleId, SEATS, WAITLIST, new byte[32], status);
        if (entries > 0) {
            jdbc.update("INSERT INTO lottery_entries (lottery_id, request_id, user_id, quantity, status,"
                    + " created_at, updated_at) SELECT ?, gen_random_uuid(), ? + g, 1 + (g % 2),"
                    + " 'ENTERED', now(), now() FROM generate_series(1, ?) g", lotteryId, USER_BASE, entries);
        }
        return lotteryId;
    }

    // 응모가 몇 시간에 걸쳐 쌓인 상태를 흉내 내려고 넣은 뒤 VACUUM ANALYZE로 가시성 맵·통계를 맞추고 CHECKPOINT한다
    private void prepare() {
        exec("VACUUM (ANALYZE) lottery_entries");
        exec("CHECKPOINT");
    }

    private void drawStepsWithoutLost(Long lotteryId) {
        lotteryRepository.markDrawn(lotteryId);
        var lottery = lotteryRepository.findById(lotteryId).orElseThrow();
        List<DrawEntrant> ranked = DrawRanker.rank(lottery.getSeed(), entryRepository.findDrawEntrants(lotteryId));
        var allocation = SeatAllocator.draw(ranked, seatPort.findLotterySeats(lottery.getScheduleId()),
                lottery.getWaitlistCount());
        entryRepository.saveDrawResults(toDrawResults(ranked, allocation));
    }

    private long countStatus(Long lotteryId, String status) {
        return jdbc.queryForObject("SELECT count(*) FROM lottery_entries WHERE lottery_id = ? AND status = ?",
                Long.class, lotteryId, status);
    }

    // ---------------------------------------------------------------- 통계

    private record Snap(long upd, long hot, long dead, long heap, Map<String, Long> indexes, String lsn,
                        long walRecords, long walFpi) {
    }

    private Snap snapAfterFlush(Connection c) throws SQLException, InterruptedException {
        exec(c, "SELECT pg_stat_force_next_flush()");
        Thread.sleep(300);
        exec(c, "SELECT pg_stat_clear_snapshot()");
        return snap(c);
    }

    private Snap snap(Connection c) throws SQLException {
        long upd;
        long hot;
        long dead;
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT n_tup_upd, n_tup_hot_upd, n_dead_tup FROM pg_stat_user_tables WHERE relname = 'lottery_entries'")) {
            rs.next();
            upd = rs.getLong(1);
            hot = rs.getLong(2);
            dead = rs.getLong(3);
        }
        long heap = longQuery(c, "SELECT pg_relation_size('lottery_entries')");
        Map<String, Long> indexes = new LinkedHashMap<>();
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT indexrelid::regclass::text, pg_relation_size(indexrelid) FROM pg_index"
                        + " WHERE indrelid = 'lottery_entries'::regclass ORDER BY 1")) {
            while (rs.next()) {
                indexes.put(rs.getString(1), rs.getLong(2));
            }
        }
        String lsn = stringQuery(c, "SELECT pg_current_wal_insert_lsn()::text");
        long walRecords;
        long walFpi;
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(
                "SELECT wal_records, wal_fpi FROM pg_stat_wal")) {
            rs.next();
            walRecords = rs.getLong(1);
            walFpi = rs.getLong(2);
        }
        return new Snap(upd, hot, dead, heap, indexes, lsn, walRecords, walFpi);
    }

    private String walDiff(Connection c, String fromLsn) throws SQLException {
        return stringQuery(c, "SELECT pg_wal_lsn_diff(pg_current_wal_insert_lsn(), '" + fromLsn + "'::pg_lsn)::bigint::text");
    }

    private static long singleUpdate(Connection c, Long lotteryId) throws SQLException {
        try (var ps = c.prepareStatement(OLD_LOST_SQL)) {
            ps.setLong(1, lotteryId);
            return ps.executeUpdate();
        }
    }

    private static long chunkUpdate(Connection c, Long lotteryId, int chunk) throws SQLException {
        long total = 0;
        int updated;
        try (var ps = c.prepareStatement(CHUNK_LOST_SQL)) {
            do {
                ps.setLong(1, lotteryId);
                ps.setInt(2, chunk);
                updated = ps.executeUpdate();
                total += updated;
            } while (updated == chunk);
        }
        return total;
    }

    // ---------------------------------------------------------------- 실행 계획

    private void explainAll(StringBuilder out, String state, Long lotteryId) throws SQLException {
        Map<String, String> queries = new LinkedHashMap<>();
        queries.put("findDrawEntrantRows", "SELECT id, quantity FROM lottery_entries WHERE lottery_id = " + lotteryId
                + " AND status = 'ENTERED' ORDER BY id");
        queries.put("markLostChunk(5000)", CHUNK_LOST_SQL.replaceFirst("\\?", String.valueOf(lotteryId))
                .replaceFirst("\\?", "5000"));
        queries.put("markRemainingLost(이전 한 문장)", OLD_LOST_SQL.replace("?", String.valueOf(lotteryId)));
        queries.put("lockNextUnassignedWinner", "SELECT e.id, e.lottery_id, l.schedule_id, e.user_id, e.quantity"
                + " FROM lottery_entries e JOIN lotteries l ON l.id = e.lottery_id"
                + " WHERE e.status = 'WON' AND e.reservation_id IS NULL AND l.status = 'DRAWN'"
                + " AND e.id NOT IN (-1) ORDER BY e.draw_rank, e.id LIMIT 1 FOR UPDATE OF e SKIP LOCKED");
        queries.put("sumTakenSeats", "SELECT coalesce(sum(quantity), 0) FROM lottery_entries WHERE lottery_id = "
                + lotteryId + " AND status IN ('WON', 'PAID')");
        queries.put("findWaitlistRows", "SELECT id, quantity FROM lottery_entries WHERE lottery_id = " + lotteryId
                + " AND status = 'WAITLISTED' ORDER BY draw_rank, id");
        queries.put("closeExpiredWaitlists", "UPDATE lottery_entries e SET status = 'LOST', updated_at = now()"
                + " FROM lotteries l WHERE e.lottery_id = l.id AND l.status = 'DRAWN'"
                + " AND l.draw_at + interval '30 minutes' <= now() AND e.status = 'WAITLISTED'");
        queries.put("hasUnsettled", "SELECT EXISTS (SELECT 1 FROM lottery_entries WHERE lottery_id = " + lotteryId
                + " AND status IN ('WON', 'WAITLISTED', 'ENTERED'))");
        queries.put("findFinishDueIds", "SELECT l.id FROM lotteries l WHERE l.status = 'DRAWN' AND l.deleted_at IS NULL"
                + " AND NOT EXISTS (SELECT 1 FROM lottery_entries e WHERE e.lottery_id = l.id"
                + " AND e.status IN ('WON', 'WAITLISTED', 'ENTERED')) ORDER BY l.draw_at, l.id");
        queries.put("findLostPendingIds", "SELECT l.id FROM lotteries l WHERE l.status = 'DRAWN' AND l.deleted_at IS NULL"
                + " AND EXISTS (SELECT 1 FROM lottery_entries e WHERE e.lottery_id = l.id AND e.status = 'ENTERED')"
                + " ORDER BY l.draw_at, l.id");
        queries.put("countUnsettledWinners", "SELECT count(*) FROM lottery_entries WHERE status = 'WON'"
                + " AND deleted_at IS NULL");
        queries.put("myEntry(findByLotteryIdAndUserId)", "SELECT * FROM lottery_entries WHERE lottery_id = "
                + lotteryId + " AND user_id = " + (USER_BASE + 150_000));
        queries.put("cancelIfOpen", "UPDATE lottery_entries e SET status = 'CANCELED', updated_at = now(),"
                + " updated_by = 1 FROM lotteries l WHERE e.lottery_id = l.id AND e.lottery_id = " + lotteryId
                + " AND e.user_id = " + (USER_BASE + 150_000) + " AND e.status = 'ENTERED'"
                + " AND l.status = 'OPEN' AND now() < l.entry_end_at");

        out.append("\n## ").append(state).append('\n');
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            for (var q : queries.entrySet()) {
                String plan = "";
                // 세 번 실행해 캐시를 데운 뒤 마지막 계획을 남긴다. 쓰기 쿼리는 매번 롤백한다
                for (int i = 0; i < 3; i++) {
                    StringBuilder p = new StringBuilder();
                    try (Statement s = c.createStatement();
                         ResultSet rs = s.executeQuery("EXPLAIN (ANALYZE, BUFFERS) " + q.getValue())) {
                        while (rs.next()) {
                            p.append(rs.getString(1)).append('\n');
                        }
                    }
                    c.rollback();
                    plan = p.toString();
                }
                out.append("\n### ").append(q.getKey()).append('\n').append(plan);
            }
        }
    }

    // ---------------------------------------------------------------- 도우미

    private void exec(String sql) {
        jdbc.execute(sql);
    }

    private static void exec(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static long longQuery(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    private static String stringQuery(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private static long sum(Map<String, Long> m) {
        return m.values().stream().mapToLong(Long::longValue).sum();
    }

    private static String ms(long from, long to) {
        return String.valueOf((to - from) / 1_000_000);
    }

    private static void header(String file, String header) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(file), header + "\n", StandardCharsets.UTF_8);
    }

    private static void append(String file, String line) throws IOException {
        System.out.println("[E2] " + file + " " + line);
        Files.writeString(OUT.resolve(file), line + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND);
    }

    private static List<DrawResult> toDrawResults(List<DrawEntrant> ranked, SeatAllocator.DrawAllocation allocation) {
        Map<Long, Integer> rank = new HashMap<>();
        for (int i = 0; i < ranked.size(); i++) {
            rank.put(ranked.get(i).entryId(), i + 1);
        }
        List<DrawResult> results = new ArrayList<>();
        for (var winner : allocation.winners()) {
            results.add(new DrawResult(winner.entrant().entryId(), LotteryEntryStatus.WON,
                    rank.get(winner.entrant().entryId())));
        }
        for (var waitlisted : allocation.waitlisted()) {
            results.add(new DrawResult(waitlisted.entryId(), LotteryEntryStatus.WAITLISTED,
                    rank.get(waitlisted.entryId())));
        }
        return results;
    }
}
