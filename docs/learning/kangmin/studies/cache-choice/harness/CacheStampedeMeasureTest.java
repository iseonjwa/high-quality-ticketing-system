package com.iseonjwa.reservation.concert.application;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * [측정 전용, AI 작성] 실험 A: 캐시를 채운 뒤 만료시키고 N개 스레드를 한꺼번에 보내 만료 1번의 비용을 잰다.
 * MEASURE=1일 때만 돈다. 커넥션 풀과 대기 시한은 config-repo/reservation-service.yml과 같게(5, 1000ms) 둔다.
 */
@EnabledIfEnvironmentVariable(named = "MEASURE", matches = "1")
@SpringBootTest(properties = {"spring.config.import=", "spring.cloud.config.enabled=false", "eureka.client.enabled=false",
        "spring.datasource.hikari.maximum-pool-size=5", "spring.datasource.hikari.connection-timeout=1000",
        "logging.level.root=WARN", "logging.level.org.hibernate.engine.jdbc.spi.SqlExceptionHelper=OFF"})
@ActiveProfiles("test")
class CacheStampedeMeasureTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16")
            .withCommand("postgres", "-c", "shared_preload_libraries=pg_stat_statements",
                    "-c", "pg_stat_statements.track=all");
    private static final GenericContainer<?> REDIS = new GenericContainer<>("redis:8-alpine").withExposedPorts(6379);

    @DynamicPropertySource
    static void containers(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        REDIS.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    private static final int[] THREADS = {10, 100, 1000};
    private static final int ROUNDS = 5;
    private static final Duration TTL = Duration.ofSeconds(1);

    @Autowired
    ConcertDetailReader reader;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PlatformTransactionManager transactionManager;
    @Autowired
    DataSource dataSource;

    private interface Cache {
        ConcertDetail get(Long key, Supplier<ConcertDetail> loader);
    }

    private record Result(int loaderCalls, long concertCalls, long scheduleCalls, long sleepCalls, double p50, double p99,
                          double max, int pendingMax, int failures, double wallMs, String errors) {
    }

    @Test
    void 만료_순간의_DB_호출과_지연을_잰다() throws Exception {
        jdbc.execute("CREATE EXTENSION IF NOT EXISTS pg_stat_statements");
        long concertId = seed();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Map<String, Supplier<ConcertDetail>> loaders = new TreeMap<>();
        loaders.put("a_query", () -> reader.read(concertId));
        loaders.put("b_sleep20ms", () -> tx.execute(status -> {
            jdbc.query("SELECT pg_sleep(0.02)", rs -> {
            });
            return reader.read(concertId);
        }));

        String pgVersion = jdbc.queryForObject("SHOW server_version", String.class);
        Path out = Path.of(System.getenv().getOrDefault("MEASURE_OUT", "build/cache-stampede.csv"));
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (PrintWriter csv = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            csv.println("# postgres=" + pgVersion + " java=" + System.getProperty("java.version")
                    + " cpus=" + Runtime.getRuntime().availableProcessors() + " hikari=5/1000ms");
            csv.println("loader,cache,n,round,loader_calls,q_concert_calls,q_schedule_calls,pg_sleep_calls,"
                    + "p50_ms,p99_ms,max_ms,hikari_pending_max,failures,wall_ms,errors");
            // JIT·커넥션 예열. 결과는 버린다
            for (Supplier<ConcertDetail> loader : loaders.values()) {
                for (String kind : List.of("naive", "shared")) {
                    for (int i = 0; i < 3; i++) {
                        run(kind, concertId, loader, 100);
                    }
                }
            }
            for (var loader : loaders.entrySet()) {
                for (int n : THREADS) {
                    for (int round = 1; round <= ROUNDS; round++) {
                        // 순서 영향을 나누려고 회차마다 먼저 재는 캐시를 바꾼다
                        List<String> kinds = round % 2 == 1 ? List.of("naive", "shared") : List.of("shared", "naive");
                        for (String kind : kinds) {
                            Result r = run(kind, concertId, loader.getValue(), n);
                            String line = String.format(Locale.ROOT, "%s,%s,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%.2f,%d,%d,%.2f,%s",
                                    loader.getKey(), kind, n, round, r.loaderCalls(), r.concertCalls(), r.scheduleCalls(),
                                    r.sleepCalls(), r.p50(), r.p99(), r.max(), r.pendingMax(), r.failures(), r.wallMs(),
                                    r.errors());
                            csv.println(line);
                            System.out.println(line);
                        }
                    }
                }
            }
        }
    }

    private Result run(String kind, long concertId, Supplier<ConcertDetail> realLoader, int n) throws Exception {
        // 시계를 손으로 옮겨 "만료 1번"만 만든다. 측정 중에는 시계가 멈춰 있어 다시 만료되지 않는다
        AtomicLong clock = new AtomicLong();
        Cache cache;
        if (kind.equals("naive")) {
            NaiveTtlCache<Long, ConcertDetail> naive = new NaiveTtlCache<>(TTL, clock::get);
            cache = naive::get;
        } else {
            SharedLoadCache<Long, ConcertDetail> shared = new SharedLoadCache<>(TTL, detail -> true, clock::get);
            cache = shared::get;
        }
        AtomicInteger loaderCalls = new AtomicInteger();
        Supplier<ConcertDetail> counted = () -> {
            loaderCalls.incrementAndGet();
            return realLoader.get();
        };
        cache.get(concertId, counted);
        clock.addAndGet(TTL.toNanos() + 1);
        loaderCalls.set(0);

        CountDownLatch ready = new CountDownLatch(n);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(n);
        long[] latencies = new long[n];
        AtomicInteger failures = new AtomicInteger();
        Map<String, Integer> errors = new java.util.concurrent.ConcurrentHashMap<>();
        for (int i = 0; i < n; i++) {
            int index = i;
            Thread thread = new Thread(() -> {
                ready.countDown();
                try {
                    start.await();
                    long from = System.nanoTime();
                    try {
                        cache.get(concertId, counted);
                    } catch (RuntimeException e) {
                        failures.incrementAndGet();
                        errors.merge(e.getClass().getSimpleName(), 1, Integer::sum);
                    } finally {
                        latencies[index] = System.nanoTime() - from;
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
            thread.start();
        }
        ready.await();
        jdbc.execute("SELECT pg_stat_statements_reset()");

        // Hikari 대기 스레드 수를 따로 도는 스레드가 계속 읽는다(0.2ms 간격). 표본이라 순간 최대보다 작을 수 있다
        HikariDataSource hikari = unwrap();
        AtomicInteger pendingMax = new AtomicInteger();
        AtomicBoolean sampling = new AtomicBoolean(true);
        Thread sampler = new Thread(() -> {
            while (sampling.get()) {
                pendingMax.accumulateAndGet(hikari.getHikariPoolMXBean().getThreadsAwaitingConnection(), Math::max);
                java.util.concurrent.locks.LockSupport.parkNanos(200_000);
            }
        });
        sampler.start();
        long wallFrom = System.nanoTime();
        start.countDown();
        if (!done.await(120, TimeUnit.SECONDS)) {
            throw new IllegalStateException("120초 안에 끝나지 않음");
        }
        double wallMs = (System.nanoTime() - wallFrom) / 1e6;
        sampling.set(false);
        sampler.join();

        long concertCalls = calls("query ILIKE '%from concerts%' AND query NOT ILIKE '%from schedules%'");
        long scheduleCalls = calls("query ILIKE '%from schedules%'");
        long sleepCalls = calls("query ILIKE '%pg_sleep(%' AND query NOT ILIKE '%pg_stat_statements%'");
        Arrays.sort(latencies);
        StringBuilder errorText = new StringBuilder();
        new TreeMap<>(errors).forEach((k, v) -> errorText.append(k).append('=').append(v).append(';'));
        return new Result(loaderCalls.get(), concertCalls, scheduleCalls, sleepCalls, percentile(latencies, 50),
                percentile(latencies, 99), latencies[n - 1] / 1e6, pendingMax.get(), failures.get(), wallMs,
                errorText.toString());
    }

    // 최근접 순위(nearest-rank) 백분위
    private static double percentile(long[] sorted, int p) {
        int index = (int) Math.ceil(p / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, index)] / 1e6;
    }

    private HikariDataSource unwrap() throws SQLException {
        return dataSource.unwrap(HikariDataSource.class);
    }

    private long calls(String where) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(calls), 0) FROM pg_stat_statements WHERE " + where, Long.class);
    }

    // 공연 1개, 회차 5개(공연장 1개)
    private long seed() throws IOException {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Long venueId = jdbc.queryForObject("INSERT INTO venues (name, created_at, updated_at)"
                + " VALUES ('캐시 측정 공연장', now(), now()) RETURNING id", Long.class);
        Long concertId = jdbc.queryForObject("INSERT INTO concerts (title, description, version, created_at, updated_at)"
                + " VALUES ('캐시 측정 공연', '캐시 선택 측정용 공연 설명', 0, now(), now()) RETURNING id", Long.class);
        List<Integer> days = new ArrayList<>(List.of(10, 11, 12, 13, 14));
        for (int day : days) {
            jdbc.update("INSERT INTO schedules (concert_id, venue_id, starts_at, open_at, version, created_at, updated_at)"
                            + " VALUES (?, ?, ?, ?, 0, now(), now())", concertId, venueId,
                    Timestamp.from(now.plus(Duration.ofDays(day))), Timestamp.from(now.plus(Duration.ofDays(1))));
        }
        return concertId;
    }
}
