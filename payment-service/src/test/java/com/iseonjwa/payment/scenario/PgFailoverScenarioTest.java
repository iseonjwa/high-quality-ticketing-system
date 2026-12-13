package com.iseonjwa.payment.scenario;

import com.iseonjwa.payment.payment.domain.PgProvider;
import com.iseonjwa.payment.pg.application.PgClients;
import com.iseonjwa.payment.pg.infrastructure.MockPgLedgerClient;
import com.iseonjwa.payment.pg.infrastructure.MockPgProcess;
import com.iseonjwa.payment.pg.infrastructure.UnreachablePg;
import com.iseonjwa.payment.support.StubPgClients;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 대체 PG 전환 결정표(ts-team-sources-1207.md 2절)의 행마다 한 시나리오. 실제 Mock PG 두 개(기본, 대체)를 띄우고
 * 기본 PG에 장애를 건 뒤, 결제가 어느 PG에서 어떻게 확정되는지와 두 PG 원장을 합쳐 승인이 한 번인지 본다.
 *
 * <p>Note: 이중 결제는 결제 DB만 봐서는 보이지 않는다. 결제 행은 하나인데 두 PG가 각각 승인했을 수 있어서,
 * 매 시나리오 끝에 두 원장을 합친 승인 수를 센다({@link #assertApprovedOnceAcrossPgs}).
 *
 * <p>Note: 재시도 예산이 소진되는 경우는 {@code PgRetryBudgetTest}와 측정(F-c)이 본다. 여기서는 예산을 넉넉히 두어
 * 시나리오끼리 예산을 나눠 쓰며 결과가 바뀌지 않게 한다.
 */
class PgFailoverScenarioTest extends ScenarioTestBase {
    static final MockPgProcess ALT = MockPgProcess.start();

    @DynamicPropertySource
    static void failover(DynamicPropertyRegistry registry) {
        registry.add("payment.pg.failover.enabled", () -> "true");
        registry.add("payment.pg.failover.alt-base-url", ALT::baseUrl);
        registry.add("payment.pg.failover.budget-min-per-window", () -> "1000");
        registry.add("payment.pg.failover.connect-retry-max-jitter", () -> "20ms");
    }

    @Autowired
    StubPgClients stub;
    @Autowired
    @Qualifier("pgClients")
    PgClients real;

    @BeforeEach
    void routeAlt() {
        ALT.ledger().reset();
        stub.reset();
        // 대체 PG는 실제 두 번째 Mock PG로 보낸다. 기본 PG는 스파이(실제 첫 번째 Mock PG)다
        stub.route(PgProvider.MOCK_ALT, real.of(PgProvider.MOCK_ALT));
        approvalGate.circuitBreaker(PgProvider.MOCK_ALT).reset();
    }

    @AfterEach
    void resetRoutes() {
        stub.reset();
        ALT.ledger().reset();
    }

    @Test
    void 기본_PG_허가가_없으면_부르지_않고_처음부터_대체_PG로_승인한다() throws Exception {
        var reservation = newReservation();
        approvalGate.circuitBreaker().transitionToOpenState();

        var response = approve(reservation, UUID.randomUUID());

        assertEquals("APPROVED", response.paymentStatus(), String.valueOf(response.body()));
        assertRouted(reservation, "MOCK_ALT", "MOCK", "PRIMARY_UNAVAILABLE");
        assertEquals(0, PG.ledger().summary().approvedCount() + PG.ledger().summary().declinedCount(),
                "기본 PG는 호출하지 않았다");
        assertApprovedOnceAcrossPgs(reservation);
        invariantsOf(ALT.ledger()).assertHolds();
    }

    @Test
    void 연결_실패면_같은_PG에_한_번_더_보내고_또_실패하면_대체_PG로_승인한다() throws Exception {
        var reservation = newReservation();
        stub.route(PgProvider.MOCK, UnreachablePg.client());

        var response = approve(reservation, UUID.randomUUID());

        assertEquals("APPROVED", response.paymentStatus(), String.valueOf(response.body()));
        assertRouted(reservation, "MOCK_ALT", "MOCK", "NOT_SENT");
        var alt = ALT.ledger().payment(pgOrderId(reservation).toString()).orElseThrow();
        assertEquals(1, alt.approveCalls());
        assertEquals(alt.pgTxId(), pgTxId(reservation));
        assertApprovedOnceAcrossPgs(reservation);
        invariantsOf(ALT.ledger()).assertHolds();
    }

    @Test
    void 카드_거절은_재시도도_전환도_하지_않는다() throws Exception {
        var reservation = newReservation();
        armApproveFault("DECLINE");

        var response = approve(reservation, UUID.randomUUID());

        assertEquals("DECLINED", response.paymentStatus(), String.valueOf(response.body()));
        assertRouted(reservation, "MOCK", null, null);
        assertEquals(1, PG.ledger().payment(pgOrderId(reservation).toString()).orElseThrow().approveCalls());
        assertEquals(0, ALT.ledger().summary().approvedCount() + ALT.ledger().summary().declinedCount(),
                "대체 PG로 보내지 않았다");
        invariants().assertHolds();
    }

    @Test
    void 응답을_잃었는데_기본_PG가_이미_승인했으면_그_승인으로_확정하고_전환하지_않는다() throws Exception {
        var reservation = newReservation();
        armApproveFault("DROP_RESPONSE");

        var response = approve(reservation, UUID.randomUUID());

        // 다시 승인하지 않고 같은 주문 번호로 늦은 승인 방지를 걸어 이미 승인된 것을 확인했다
        assertEquals("APPROVED", response.paymentStatus(), String.valueOf(response.body()));
        // 확인 없이 전환하면 여기서 깨진다(기본 PG 승인 + 대체 PG 승인 = 이중 결제)
        assertApprovedOnceAcrossPgs(reservation);
        assertRouted(reservation, "MOCK", null, null);
        var order = PG.ledger().payment(pgOrderId(reservation).toString()).orElseThrow();
        assertEquals(1, order.approveCalls(), "승인을 다시 부르지 않았다");
        assertEquals(order.pgTxId(), pgTxId(reservation));
        invariants().assertHolds();
    }

    @Test
    void 서버_오류_뒤_기본_PG에_승인이_없음을_확정하면_대체_PG로_승인한다() throws Exception {
        var reservation = newReservation();
        armApproveFault("SERVER_ERROR");

        var response = approve(reservation, UUID.randomUUID());

        assertEquals("APPROVED", response.paymentStatus(), String.valueOf(response.body()));
        assertRouted(reservation, "MOCK_ALT", "MOCK", "CONFIRMED_ABSENT");
        var primary = PG.ledger().payment(pgOrderId(reservation).toString()).orElseThrow();
        assertEquals("CANCELED", primary.status(), "기본 PG의 이 주문은 늦은 승인 방지로 막혔다");
        assertApprovedOnceAcrossPgs(reservation);
        invariantsOf(ALT.ledger()).assertHolds();
    }

    @Test
    void 응답을_잃고_확인도_실패하면_결과_확인_대기로_두고_재확인이_기본_PG에서_확정한다() throws Exception {
        var reservation = newReservation();
        armApproveFault("DROP_RESPONSE");
        // 전환 전 확인(늦은 승인 방지 = 취소)도 서버 오류로 실패한다
        PG.applyFault("CANCEL", "SERVER_ERROR", 1);

        var response = approve(reservation, UUID.randomUUID());

        assertEquals(202, response.status(), String.valueOf(response.body()));
        assertEquals("UNKNOWN", response.paymentStatus());
        assertRouted(reservation, "MOCK", null, null);
        assertEquals(0, ALT.ledger().summary().approvedCount(), "모르는 채로 대체 PG에 보내지 않았다");

        recoverUntilIdle();

        assertEquals("APPROVED", paymentStatus(reservation));
        assertEquals(1, PG.ledger().payment(pgOrderId(reservation).toString()).orElseThrow().approveCalls());
        assertApprovedOnceAcrossPgs(reservation);
        invariants().assertHolds();
    }

    @Test
    void 복구_허가가_없어_확인할_수_없으면_전환하지_않고_결과_확인_대기로_둔다() throws Exception {
        var reservation = newReservation();
        armApproveFault("SERVER_ERROR");
        recoveryGate.circuitBreaker().transitionToOpenState();

        var response = approve(reservation, UUID.randomUUID());

        assertEquals(202, response.status(), String.valueOf(response.body()));
        assertEquals("UNKNOWN", response.paymentStatus());
        assertRouted(reservation, "MOCK", null, null);
        assertEquals(0, ALT.ledger().summary().approvedCount());

        recoveryGate.circuitBreaker().reset();
        recoverUntilIdle();

        // 서버 오류는 승인을 저장하지 않았으므로 재확인이 늦은 승인 방지 뒤 미전송 거절로 확정한다(FT-2 d와 같다)
        assertEquals("DECLINED", paymentStatus(reservation));
        assertEquals(0, PG.ledger().summary().approvedCount() + ALT.ledger().summary().approvedCount());
        invariants().assertHolds();
    }

    // 두 PG 원장을 합쳐 이 예매의 주문이 정확히 한 번 승인됐는지 본다. 이중 결제를 잡는 검사다
    private void assertApprovedOnceAcrossPgs(long reservation) {
        var orderId = pgOrderId(reservation).toString();
        var primary = PG.ledger().approvedOrders().stream().filter(order -> order.orderId().equals(orderId)).count();
        var alt = ALT.ledger().approvedOrders().stream().filter(order -> order.orderId().equals(orderId)).count();
        assertEquals(1, primary + alt, "두 PG 원장을 합친 승인 수(기본 " + primary + ", 대체 " + alt + ")");
    }

    private void assertRouted(long reservation, String provider, String from, String reason) {
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT pg_provider, pg_failover_from, pg_failover_reason FROM payments WHERE reservation_id = ?",
                reservation);
        assertEquals(provider, row.get("pg_provider"));
        if (from == null) {
            assertNull(row.get("pg_failover_from"));
            assertNull(row.get("pg_failover_reason"));
        } else {
            assertEquals(from, row.get("pg_failover_from"));
            assertEquals(reason, row.get("pg_failover_reason"));
        }
    }

    private ScenarioInvariants invariantsOf(MockPgLedgerClient ledger) {
        return new ScenarioInvariants(jdbc, ledger, gauges, meters, reconciliation, FIRST_RESERVATION, LAST_RESERVATION,
                DLQ_PARTITION);
    }
}
