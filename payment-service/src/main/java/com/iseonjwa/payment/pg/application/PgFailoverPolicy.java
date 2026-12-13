package com.iseonjwa.payment.pg.application;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 서버 쪽 대체 PG 전환과 재시도 방식. 끄면(기본) 승인 흐름은 전환·재시도 없이 기존과 같다.
 *
 * <p>전환은 서버 기본 PG가 Mock일 때 Mock → 대체 PG(모의, {@code MOCK_ALT})만 한다. 토스는 구매자가 결제창에서 받은
 * paymentKey가 있어야 승인할 수 있어 서버가 혼자 다른 PG로 옮길 수 없다(토스 모드의 전환은 프런트 폴백이 맡는다).
 *
 * @param enabled 전환·재시도를 켤지
 * @param mode 결과를 모를 때의 처리 방식. 운영 기준은 {@link Mode#DECISION_TABLE}이고 나머지 둘은 비교 측정용이다
 * @param connectRetryMaxJitter 연결 실패(요청 미전송) 뒤 같은 PG에 한 번 다시 보낼 때 기다리는 시간의 상한. 0~상한에서 고르게 뽑는다(full jitter)
 * @param naiveRetries {@link Mode#UNBOUNDED_RETRY}에서 같은 PG에 다시 보내는 최대 횟수
 */
public record PgFailoverPolicy(boolean enabled, Mode mode, Duration connectRetryMaxJitter, int naiveRetries) {
    public PgFailoverPolicy {
        Objects.requireNonNull(mode);
        Objects.requireNonNull(connectRetryMaxJitter);
        if (naiveRetries < 0) throw new IllegalArgumentException("naiveRetries는 0 이상이어야 한다");
    }

    public static PgFailoverPolicy disabled() {
        return new PgFailoverPolicy(false, Mode.DECISION_TABLE, Duration.ZERO, 0);
    }

    /** 다음 재시도 전에 기다릴 시간. 같은 순간 실패한 요청들이 같은 순간 다시 몰리지 않게 흩는다. */
    public Duration nextJitter() {
        var max = connectRetryMaxJitter.toMillis();
        return max <= 0 ? Duration.ZERO : Duration.ofMillis(ThreadLocalRandom.current().nextLong(max + 1));
    }

    public enum Mode {
        /**
         * 결정표대로 처리한다. 허가 없음 → 바로 전환, 연결 실패(미전송) → 예산 안에서 같은 PG 한 번 더, 아니면 전환,
         * 거절 → 그대로 닫음, 타임아웃·응답 유실·5xx → 같은 주문으로 상태를 확인해 승인이면 승인, 없음이 확정되면 전환,
         * 확인이 안 되면 결과 확인 대기.
         */
        DECISION_TABLE,
        /** 비교용: 결과를 모르면 확인 없이 바로 대체 PG로 보낸다. 응답만 잃은 승인이 있으면 이중 결제가 난다. */
        NAIVE_SWITCH,
        /** 비교용: 결과를 모르면 예산 없이 같은 PG에 {@code naiveRetries}번까지 다시 보낸다. 전환하지 않는다. */
        UNBOUNDED_RETRY
    }
}
