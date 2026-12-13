package com.iseonjwa.payment.payment.domain;

import com.iseonjwa.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 예매당 하나인 논리적 결제(ADR 0026).
 *
 * <p>Note: 상태와 PG 결과 컬럼은 {@code updatable = false}다. 엔티티 변경 감지로 상태를 바꾸지 못하게 하고,
 * 전이는 {@link PaymentRepository}의 조건부 UPDATE로만 한다(domain-and-states.md 4절).
 */
@Entity
@Table(name = "payments")
public class Payment extends BaseEntity {
    // 첫 PG 호출이 끝나지 않았을 때 재확인 스케줄러가 처음 집어 가는 시점
    static final Duration FIRST_RECHECK_DELAY = Duration.ofSeconds(10);
    private static final String KRW = "KRW";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "payment_no", nullable = false, updatable = false, length = 20)
    private String paymentNo;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private Long reservationId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private Long userId;

    @Column(nullable = false, updatable = false, precision = 15, scale = 0)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private PaymentMethod method;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private PaymentStatus status;

    // PG 호출 전에 저장해 PG 멱등키로 쓴다
    @Column(name = "pg_order_id", nullable = false, updatable = false)
    private UUID pgOrderId;

    // 이 결제를 처리한 PG. 승인·재확인·환불·Ops 조회가 모두 이 값으로 PG를 고른다
    @Enumerated(EnumType.STRING)
    @Column(name = "pg_provider", nullable = false, updatable = false, length = 10)
    private PgProvider pgProvider;

    @Column(name = "pg_tx_id", updatable = false, length = 200)
    private String pgTxId;

    // 서버 쪽 대체 PG로 옮겨 온 결제만 값이 있다. 처음 고른 PG와 옮긴 이유다. 승인 중 전환은 조건부 UPDATE로만 쓴다
    @Enumerated(EnumType.STRING)
    @Column(name = "pg_failover_from", updatable = false, length = 10)
    private PgProvider pgFailoverFrom;

    @Column(name = "pg_failover_reason", updatable = false, length = 30)
    private String pgFailoverReason;

    @Column(name = "pg_approved_amount", updatable = false, precision = 15, scale = 0)
    private BigDecimal pgApprovedAmount;

    @Enumerated(EnumType.STRING)
    @Column(name = "decline_code", updatable = false, length = 30)
    private DeclineReason declineCode;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "unknown_retry_count", nullable = false, updatable = false)
    private int unknownRetryCount;

    @Column(name = "next_check_at", updatable = false)
    private Instant nextCheckAt;

    @Column(name = "approved_at", updatable = false)
    private Instant approvedAt;

    @Column(name = "refunded_at", updatable = false)
    private Instant refundedAt;

    protected Payment() {}

    private Payment(String paymentNo, Long reservationId, Long userId, BigDecimal amount, PaymentMethod method,
            UUID pgOrderId, PgProvider pgProvider, Instant now) {
        this.paymentNo = paymentNo;
        this.reservationId = reservationId;
        this.userId = userId;
        this.amount = amount;
        this.currency = KRW;
        this.method = method;
        this.status = PaymentStatus.REQUESTED;
        this.pgOrderId = pgOrderId;
        this.pgProvider = pgProvider;
        this.nextCheckAt = now.plus(FIRST_RECHECK_DELAY);
    }

    // 승인 API의 TX1이 만드는 첫 상태다. 금액은 검증을 마친 토큰 금액이다.
    public static Payment request(String paymentNo, Long reservationId, Long userId, BigDecimal amount,
            PaymentMethod method, UUID pgOrderId, PgProvider pgProvider, Instant now) {
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("결제 금액은 0보다 커야 합니다");
        }
        Objects.requireNonNull(pgProvider, "pgProvider");
        return new Payment(paymentNo, reservationId, userId, amount, method, pgOrderId, pgProvider, now);
    }

    /**
     * 토스처럼 승인 전에 PG가 거래 식별자를 정해 준 경우 TX1에서 먼저 저장한다(ADR 0023 결정 6).
     * 저장하기 전의 새 결제에만 쓴다. 승인 응답이 와도 같은 값이 다시 기록된다.
     */
    public Payment withPgTxId(String pgTxId) {
        if (status != PaymentStatus.REQUESTED || pgTxId == null || pgTxId.isBlank()) {
            throw new IllegalStateException("REQUESTED 결제에만 비어 있지 않은 PG 거래 식별자를 미리 기록할 수 있습니다");
        }
        this.pgTxId = pgTxId;
        return this;
    }

    /**
     * 기본 PG가 허가를 주지 않아(CB OPEN 등) 처음부터 대체 PG로 만드는 결제에 전환 기록을 남긴다. 저장하기 전의 새 결제에만 쓴다.
     */
    public Payment withFailover(PgProvider from, String reason) {
        if (status != PaymentStatus.REQUESTED || from == null || from == pgProvider || reason == null) {
            throw new IllegalStateException("REQUESTED 결제에만 다른 PG에서 옮겨 온 기록을 남길 수 있습니다");
        }
        this.pgFailoverFrom = from;
        this.pgFailoverReason = reason;
        return this;
    }

    public Long getId() { return id; }
    public String getPaymentNo() { return paymentNo; }
    public Long getReservationId() { return reservationId; }
    public Long getUserId() { return userId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public PaymentMethod getMethod() { return method; }
    public PaymentStatus getStatus() { return status; }
    public UUID getPgOrderId() { return pgOrderId; }
    public PgProvider getPgProvider() { return pgProvider; }
    public PgProvider getPgFailoverFrom() { return pgFailoverFrom; }
    public String getPgFailoverReason() { return pgFailoverReason; }
    public String getPgTxId() { return pgTxId; }
    public BigDecimal getPgApprovedAmount() { return pgApprovedAmount; }
    public DeclineReason getDeclineCode() { return declineCode; }
    public int getUnknownRetryCount() { return unknownRetryCount; }
    public Instant getNextCheckAt() { return nextCheckAt; }
    public Instant getApprovedAt() { return approvedAt; }
    public Instant getRefundedAt() { return refundedAt; }
}
