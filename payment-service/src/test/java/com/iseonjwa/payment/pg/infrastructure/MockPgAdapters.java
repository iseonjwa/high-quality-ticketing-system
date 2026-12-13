package com.iseonjwa.payment.pg.infrastructure;

import com.iseonjwa.payment.pg.application.PgClient;

import java.time.Duration;

/** 테스트가 고른 Mock PG 프로세스를 가리키는 어댑터. 운영 설정과 같은 시간 제한(연결 500ms, 응답 2초)을 쓴다. */
public final class MockPgAdapters {
    private MockPgAdapters() {}

    public static PgClient at(String baseUrl) {
        return MockPgAdapter.create(baseUrl, Duration.ofMillis(500), Duration.ofSeconds(2), true);
    }
}
