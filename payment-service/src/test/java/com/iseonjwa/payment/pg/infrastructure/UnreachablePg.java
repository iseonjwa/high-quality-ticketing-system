package com.iseonjwa.payment.pg.infrastructure;

import com.iseonjwa.payment.pg.application.PgClient;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;

/**
 * 아무도 듣지 않는 포트를 가리키는 Mock PG 어댑터. 연결이 거절되어 요청이 PG에 가지 않은 경우(미전송)를 만든다.
 *
 * <p>Note: 공용 Mock PG 프로세스를 내리면 같은 JVM의 다른 시나리오가 깨진다. 그래서 프로세스를 내리는 대신 이 PG만 닫힌 포트로 보낸다.
 */
public final class UnreachablePg {
    private UnreachablePg() {}

    public static PgClient client() {
        int port;
        try (var socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return MockPgAdapters.at("http://127.0.0.1:" + port);
    }
}
