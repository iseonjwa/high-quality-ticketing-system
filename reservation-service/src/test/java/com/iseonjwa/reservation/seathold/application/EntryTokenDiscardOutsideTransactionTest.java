package com.iseonjwa.reservation.seathold.application;

import com.iseonjwa.common.response.BusinessException;
import com.iseonjwa.reservation.queue.application.QueueService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

/**
 * 선점에 쓴 입장 토큰의 대기열 정리가 선점 트랜잭션 밖에서 실행되는지 지키는 회귀 테스트(ADR 0053, ISE-317).
 *
 * <p>Note: {@code AFTER_COMMIT} 리스너나 {@code afterCommit} 콜백 안에서 정리하면 커밋은 끝났어도 트랜잭션 마무리(커넥션 반납)
 * 전이라, 대기열 Redis가 느린 만큼 DB 커넥션을 쥔다. 이 경우 오류 없이 기능은 그대로라 테스트로만 잡을 수 있다.
 * 그 시점에는 {@code isActualTransactionActive}와 {@code isSynchronizationActive}가 아직 참이다.
 * 정리를 어떤 방식(직접 호출·이벤트)으로 부르든 마지막에 닿는 {@link QueueService#discardEntryToken}에서 확인한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.config.import=", "spring.cloud.config.enabled=false", "eureka.client.enabled=false"})
@ActiveProfiles("test")
class EntryTokenDiscardOutsideTransactionTest {
    private static final long USER = 917_000_001L;
    private static final long SEAT_PRICE = 165000L;
    private static final String CONCERT_TITLE = "ISE-317 정리 시점 테스트";

    private final List<Long> createdVenueIds = new ArrayList<>();
    // 정리가 불릴 때마다 그 순간 트랜잭션 안이었는지 남긴다
    private final List<Boolean> calledInTransaction = new CopyOnWriteArrayList<>();

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    SyncSeatHoldService seatHold;
    @MockitoSpyBean
    QueueService queue;

    private Long scheduleId;
    private List<Long> seatIds;

    @BeforeEach
    void setUp() {
        // 실제 Redis는 부르지 않는다. 확인할 것은 정리가 불린 시점뿐이다
        doAnswer(invocation -> {
            calledInTransaction.add(TransactionSynchronizationManager.isActualTransactionActive()
                    || TransactionSynchronizationManager.isSynchronizationActive());
            return null;
        }).when(queue).discardEntryToken(anyLong(), anyLong(), anyString());
        scheduleId = createSchedule();
        seatIds = createSeats(scheduleId, 3);
    }

    @AfterEach
    void cleanUp() {
        for (var venueId : createdVenueIds) {
            var scheduleIds = "(SELECT id FROM schedules WHERE venue_id = ?)";
            var reservationIds = "(SELECT id FROM reservations WHERE schedule_id IN " + scheduleIds + ")";
            jdbc.update("DELETE FROM seat_hold_requests WHERE schedule_id IN " + scheduleIds, venueId);
            jdbc.update("DELETE FROM reservation_status_histories WHERE reservation_id IN " + reservationIds, venueId);
            jdbc.update("DELETE FROM reservation_seats WHERE reservation_id IN " + reservationIds, venueId);
            jdbc.update("DELETE FROM reservations WHERE schedule_id IN " + scheduleIds, venueId);
            jdbc.update("DELETE FROM user_schedule_quotas WHERE schedule_id IN " + scheduleIds, venueId);
            jdbc.update("DELETE FROM schedule_seats WHERE schedule_id IN " + scheduleIds, venueId);
            jdbc.update("DELETE FROM schedules WHERE venue_id = ?", venueId);
            jdbc.update("DELETE FROM venue_seats WHERE venue_id = ?", venueId);
            jdbc.update("DELETE FROM venues WHERE id = ?", venueId);
        }
        jdbc.update("DELETE FROM concerts WHERE title = ? AND id NOT IN (SELECT concert_id FROM schedules)",
                CONCERT_TITLE);
    }

    @Test
    void 선점이_성공하면_트랜잭션_밖에서_정리한다() {
        seatHold.hold(new HoldSeatsCommand(USER, UUID.randomUUID(), scheduleId, List.of(seatIds.get(0)), newJti()));

        assertEquals(List.of(false), calledInTransaction);
    }

    @Test
    void 이미_쓴_토큰으로_거절될_때도_트랜잭션_밖에서_정리한다() {
        var jti = newJti();
        seatHold.hold(new HoldSeatsCommand(USER, UUID.randomUUID(), scheduleId, List.of(seatIds.get(0)), jti));

        var rejected = assertThrows(BusinessException.class, () -> seatHold.hold(
                new HoldSeatsCommand(USER, UUID.randomUUID(), scheduleId, List.of(seatIds.get(1)), jti)));

        assertEquals(SeatHoldErrorCode.ENTRY_TOKEN_USED, rejected.getErrorCode());
        // 성공 뒤 한 번, 거절 때 한 번 더(앞선 정리가 실패했을 경우를 대비한 재정리)
        assertEquals(List.of(false, false), calledInTransaction);
    }

    @Test
    void 자동_배정_선점도_트랜잭션_밖에서_정리한다() {
        seatHold.holdAuto(new AutoHoldSeatsCommand(USER, UUID.randomUUID(), scheduleId, null, "A", 1, newJti()));

        assertEquals(1, calledInTransaction.size());
        assertFalse(calledInTransaction.getFirst());
    }

    private static String newJti() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private Long createSchedule() {
        var venueId = jdbc.queryForObject("INSERT INTO venues (name, created_at, updated_at)"
                + " VALUES ('ISE-317 테스트 공연장', now(), now()) RETURNING id", Long.class);
        createdVenueIds.add(venueId);
        var concertId = jdbc.queryForObject("INSERT INTO concerts (title, version, created_at, updated_at)"
                + " VALUES (?, 0, now(), now()) RETURNING id", Long.class, CONCERT_TITLE);
        return jdbc.queryForObject("INSERT INTO schedules (concert_id, venue_id, starts_at, open_at, version,"
                + " created_at, updated_at) VALUES (?, ?, now() + interval '1 day', now() - interval '1 minute',"
                + " 0, now(), now()) RETURNING id", Long.class, concertId, venueId);
    }

    private List<Long> createSeats(Long scheduleId, int count) {
        var venueId = jdbc.queryForObject("SELECT venue_id FROM schedules WHERE id = ?", Long.class, scheduleId);
        var ids = new ArrayList<Long>();
        for (var i = 0; i < count; i++) {
            var venueSeatId = jdbc.queryForObject("INSERT INTO venue_seats (venue_id, section, row_no, seat_no, grade,"
                    + " created_at, updated_at) VALUES (?, 'A', 1, ?, 'VIP', now(), now()) RETURNING id",
                    Long.class, venueId, i + 1);
            ids.add(jdbc.queryForObject("INSERT INTO schedule_seats (schedule_id, venue_seat_id, section, grade, price,"
                    + " status, created_at, updated_at) VALUES (?, ?, 'A', 'VIP', ?, 'AVAILABLE', now(), now())"
                    + " RETURNING id", Long.class, scheduleId, venueSeatId, SEAT_PRICE));
        }
        return ids;
    }
}
