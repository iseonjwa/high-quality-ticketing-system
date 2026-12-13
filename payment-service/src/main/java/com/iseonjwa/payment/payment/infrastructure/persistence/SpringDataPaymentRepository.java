package com.iseonjwa.payment.payment.infrastructure.persistence;

import com.iseonjwa.payment.payment.domain.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

// Note: 전이 쿼리는 영속성 컨텍스트를 거치지 않으므로 실행 전 flush, 실행 후 clear로 엔티티 캐시가 낡지 않게 한다.
// 종결(APPROVED·DECLINED)과 NEEDS_MANUAL_CHECK는 next_check_at을 비워 스케줄러가 더 집지 않게 한다.
interface SpringDataPaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByReservationId(Long reservationId);

    Optional<Payment> findByIdAndUserId(Long id, Long userId);

    // 재확인 대상 한 건을 잠근다. 다른 워커가 잠근 행은 기다리지 않고 건너뛴다(events-and-reliability.md 6절)
    @Query(nativeQuery = true, value = """
            SELECT * FROM payments
            WHERE status IN ('REQUESTED', 'UNKNOWN') AND next_check_at <= :now
            ORDER BY next_check_at
            LIMIT 1
            FOR UPDATE SKIP LOCKED
            """)
    Optional<Payment> findDueForRecheckForUpdate(@Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET next_check_at = :leaseUntil, unknown_retry_count = unknown_retry_count + 1, updated_at = :now,
                updated_by = NULL
            WHERE id = :id AND status = :status AND next_check_at <= :now
            """)
    int claimRecheck(@Param("id") Long id, @Param("status") String status, @Param("leaseUntil") Instant leaseUntil,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET next_check_at = :nextCheckAt, updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = 'UNKNOWN'
            """)
    int rescheduleCheck(@Param("id") Long id, @Param("nextCheckAt") Instant nextCheckAt, @Param("now") Instant now);

    // 승인 중 대체 PG 전환. 재확인이 아직 맡지 않은(시도 0회) REQUESTED 결제만 옮기고 첫 재확인 시각을 뒤로 민다
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET pg_provider = :to, pg_failover_from = :from, pg_failover_reason = :reason,
                next_check_at = :nextCheckAt, updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = 'REQUESTED' AND pg_provider = :from AND unknown_retry_count = 0
            """)
    int switchProvider(@Param("id") Long id, @Param("from") String from, @Param("to") String to,
            @Param("reason") String reason, @Param("nextCheckAt") Instant nextCheckAt, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET status = 'APPROVED', pg_tx_id = :pgTxId, pg_approved_amount = :pgApprovedAmount,
                approved_at = :approvedAt, next_check_at = NULL, updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = :from
            """)
    int approve(@Param("id") Long id, @Param("from") String from, @Param("pgTxId") String pgTxId,
            @Param("pgApprovedAmount") BigDecimal pgApprovedAmount, @Param("approvedAt") Instant approvedAt,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET status = 'DECLINED', decline_code = :reason, next_check_at = NULL, updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = :from
            """)
    int decline(@Param("id") Long id, @Param("from") String from, @Param("reason") String reason,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET status = 'UNKNOWN', next_check_at = :nextCheckAt, updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = :from
            """)
    int markUnknown(@Param("id") Long id, @Param("from") String from, @Param("nextCheckAt") Instant nextCheckAt,
            @Param("now") Instant now);

    // COALESCE: 재조회 소진처럼 PG 정보가 없는 전이가 이전에 저장한 값을 지우지 않게 한다
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET status = 'NEEDS_MANUAL_CHECK', pg_tx_id = COALESCE(:pgTxId, pg_tx_id),
                pg_approved_amount = COALESCE(:pgApprovedAmount, pg_approved_amount),
                approved_at = COALESCE(:approvedAt, approved_at), next_check_at = NULL,
                updated_at = :now, updated_by = NULL
            WHERE id = :id AND status = :from
            """)
    int markNeedsManualCheck(@Param("id") Long id, @Param("from") String from, @Param("pgTxId") String pgTxId,
            @Param("pgApprovedAmount") BigDecimal pgApprovedAmount, @Param("approvedAt") Instant approvedAt,
            @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payments
            SET status = 'REFUNDED', refunded_at = :refundedAt, next_check_at = NULL, updated_at = :now,
                updated_by = NULL
            WHERE id = :id AND status = :from
            """)
    int markRefunded(@Param("id") Long id, @Param("from") String from, @Param("refundedAt") Instant refundedAt,
            @Param("now") Instant now);
}
