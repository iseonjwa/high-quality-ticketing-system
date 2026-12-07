package com.iseonjwa.payment.pg.application;

import com.iseonjwa.payment.payment.domain.PgProvider;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;

/** PG마다 따로 두는 재시도 예산. 한 PG의 장애가 다른 PG의 재시도 여유를 쓰지 않게 나눈다. */
public final class PgRetryBudgets {
    private final Map<PgProvider, PgRetryBudget> budgets = new EnumMap<>(PgProvider.class);

    public PgRetryBudgets(Function<PgProvider, PgRetryBudget> factory) {
        for (var provider : PgProvider.values()) budgets.put(provider, factory.apply(provider));
    }

    public PgRetryBudget of(PgProvider provider) {
        return budgets.get(provider);
    }
}
