package com.iseonjwa.payment.pg.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PgRetryBudgetTest {
    private final AtomicLong now = new AtomicLong(1_000_000);

    private PgRetryBudget budget(int minPerWindow) {
        return new PgRetryBudget(0.1, Duration.ofSeconds(10), minPerWindow, now::get);
    }

    @Test
    void 첫_요청이_없으면_최소_허용량까지만_추가_호출을_준다() {
        var budget = budget(3);

        assertEquals(3, acquireAll(budget));
    }

    @Test
    void 최근_창_첫_요청의_10퍼센트와_최소_허용량까지_준다() {
        var budget = budget(0);
        for (var i = 0; i < 100; i++) budget.recordFirst();

        assertEquals(10, acquireAll(budget));
    }

    @Test
    void 창이_지나면_예전_첫_요청과_추가_호출은_세지_않는다() {
        var budget = budget(0);
        for (var i = 0; i < 100; i++) budget.recordFirst();
        acquireAll(budget);
        assertFalse(budget.tryAcquire());

        now.addAndGet(Duration.ofSeconds(11).toMillis());

        assertFalse(budget.tryAcquire(), "새 창에는 첫 요청이 없다");
        for (var i = 0; i < 20; i++) budget.recordFirst();
        assertEquals(2, acquireAll(budget));
    }

    @Test
    void 창_안에서는_오래된_칸도_센다() {
        var budget = budget(0);
        for (var i = 0; i < 50; i++) budget.recordFirst();
        now.addAndGet(9_000);
        for (var i = 0; i < 50; i++) budget.recordFirst();

        assertTrue(budget.tryAcquire());
        assertEquals(9, acquireAll(budget), "100건의 10% 중 하나는 위에서 썼다");
    }

    private static int acquireAll(PgRetryBudget budget) {
        var granted = 0;
        while (budget.tryAcquire()) {
            granted++;
            if (granted > 10_000) throw new AssertionError("예산이 끝나지 않는다");
        }
        return granted;
    }
}
