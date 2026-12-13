package com.iseonjwa.reservation.concert.application;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** [측정 전용, AI 작성] 비교용: get → 없거나 만료 → loader → put. 읽는 중인 요청을 합치지 않는다. */
final class NaiveTtlCache<K, V> {

    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final LongSupplier nanoTime;

    NaiveTtlCache(Duration ttl, LongSupplier nanoTime) {
        this.ttlNanos = ttl.toNanos();
        this.nanoTime = nanoTime;
    }

    V get(K key, Supplier<V> loader) {
        Entry<V> current = entries.get(key);
        if (current != null && nanoTime.getAsLong() - current.storedAt() < ttlNanos) {
            return current.value();
        }
        V value = loader.get();
        entries.put(key, new Entry<>(value, nanoTime.getAsLong()));
        return value;
    }

    private record Entry<V>(V value, long storedAt) {
    }
}
