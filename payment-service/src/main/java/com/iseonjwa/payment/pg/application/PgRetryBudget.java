package com.iseonjwa.payment.pg.application;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * PG 하나의 재시도 예산. 최근 창(기본 10초)의 첫 승인 요청 수에 비율(기본 10%)을 곱한 만큼만 추가 호출(재시도·상태 조회)을
 * 허락한다. 예산을 넘으면 재시도하지 않고 호출한 쪽이 전환하거나 결과 확인 대기로 둔다.
 *
 * <p>Note: 장애 중인 PG에 재시도가 몰리면 요청 수가 재시도 배수만큼 늘어 회복을 늦춘다(재시도 폭풍). 횟수 상한(요청마다 N번)은
 * 요청이 많을수록 증폭도 같이 커지므로, 전체 요청에 비례하는 상한을 둔다. 트래픽이 거의 없을 때도 시험 삼아 몇 번은 해 볼 수 있게
 * 창마다 최소 허용 수({@code minPerWindow})를 더한다.
 *
 * <p>창은 1초 칸 단위로 굴린다. 정확한 슬라이딩 창보다 최대 1칸만큼 오래된 요청을 더 셀 수 있지만 잠금 한 번으로 끝난다.
 */
public final class PgRetryBudget {
    private final double ratio;
    private final int minPerWindow;
    private final long bucketMillis;
    private final long[] firsts;
    private final long[] extras;
    private final long[] bucketIds;
    private final LongSupplier millis;

    public PgRetryBudget(double ratio, Duration window, int minPerWindow, LongSupplier millis) {
        if (ratio < 0) throw new IllegalArgumentException("ratio는 0 이상이어야 한다");
        if (minPerWindow < 0) throw new IllegalArgumentException("minPerWindow는 0 이상이어야 한다");
        var buckets = (int) Math.max(1, window.toSeconds());
        this.ratio = ratio;
        this.minPerWindow = minPerWindow;
        this.bucketMillis = window.toMillis() / buckets;
        this.firsts = new long[buckets];
        this.extras = new long[buckets];
        this.bucketIds = new long[buckets];
        this.millis = Objects.requireNonNull(millis);
    }

    /** 첫 승인 요청 한 건을 센다(예산의 분모). */
    public synchronized void recordFirst() {
        firsts[slot(currentBucket())]++;
    }

    /** 추가 호출 한 번을 쓸 수 있으면 쓰고 true. 넘으면 아무것도 세지 않고 false다. */
    public synchronized boolean tryAcquire() {
        var bucket = currentBucket();
        var slot = slot(bucket);
        long firstSum = 0, extraSum = 0;
        for (var i = 0; i < firsts.length; i++) {
            // 창을 벗어난 칸은 아직 덮어쓰지 않았어도 세지 않는다
            if (bucket - bucketIds[i] >= firsts.length) continue;
            firstSum += firsts[i];
            extraSum += extras[i];
        }
        if (extraSum >= minPerWindow + (long) Math.floor(firstSum * ratio)) return false;
        extras[slot]++;
        return true;
    }

    private long currentBucket() {
        return millis.getAsLong() / bucketMillis;
    }

    // 지금 칸을 고른다. 칸이 예전 시각의 것이면 비우고 쓴다
    private int slot(long bucket) {
        var slot = (int) Math.floorMod(bucket, (long) firsts.length);
        if (bucketIds[slot] != bucket) {
            firsts[slot] = 0;
            extras[slot] = 0;
            bucketIds[slot] = bucket;
        }
        return slot;
    }
}
