package com.iseonjwa.payment.pg.infrastructure;

import com.iseonjwa.payment.pg.application.PgFailoverPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * 서버 쪽 대체 PG 전환 설정({@code payment.pg.failover}). 비우면 꺼진다.
 *
 * @param enabled 켜면 대체 PG(모의) 어댑터를 만들고 승인 흐름이 결정표대로 전환·재시도한다
 * @param altBaseUrl 대체 PG(모의)로 쓰는 두 번째 Mock PG 주소. 켤 때 필요하다
 * @param mode 결과를 모를 때의 처리. 비우면 결정표다. 나머지는 비교 측정용이다
 * @param budgetRatio 재시도 예산 비율. 최근 창 첫 요청의 이 비율까지만 추가 호출을 한다. 비우면 0.1(10%)
 * @param budgetWindow 재시도 예산 창. 비우면 10초
 * @param budgetMinPerWindow 창마다 비율과 별도로 허락하는 추가 호출 수. 요청이 적을 때도 몇 번은 확인해 보게 한다. 비우면 3
 * @param connectRetryMaxJitter 연결 실패 뒤 다시 보낼 때 대기 상한(full jitter). 비우면 100ms. 사용자가 응답을 기다리는 동안이라 짧게 둔다
 * @param naiveRetries 비교 모드 {@code UNBOUNDED_RETRY}의 재시도 횟수. 비우면 3
 */
@ConfigurationProperties(prefix = "payment.pg.failover")
public record PgFailoverProperties(Boolean enabled, String altBaseUrl, PgFailoverPolicy.Mode mode, Double budgetRatio,
        Duration budgetWindow, Integer budgetMinPerWindow, Duration connectRetryMaxJitter, Integer naiveRetries) {
    public PgFailoverProperties {
        enabled = enabled != null && enabled;
        mode = mode != null ? mode : PgFailoverPolicy.Mode.DECISION_TABLE;
        budgetRatio = budgetRatio != null ? budgetRatio : 0.1;
        budgetWindow = budgetWindow != null ? budgetWindow : Duration.ofSeconds(10);
        budgetMinPerWindow = budgetMinPerWindow != null ? budgetMinPerWindow : 3;
        connectRetryMaxJitter = connectRetryMaxJitter != null ? connectRetryMaxJitter : Duration.ofMillis(100);
        naiveRetries = naiveRetries != null ? naiveRetries : 3;
        if (enabled && (altBaseUrl == null || altBaseUrl.isBlank())) {
            throw new IllegalArgumentException("payment.pg.failover.enabled=true이면 payment.pg.failover.alt-base-url이 필요합니다");
        }
    }

    /** 설정을 비운 것과 같다(전환 꺼짐). */
    public static PgFailoverProperties disabled() {
        return new PgFailoverProperties(null, null, null, null, null, null, null, null);
    }

    PgFailoverPolicy policy() {
        return new PgFailoverPolicy(enabled, mode, connectRetryMaxJitter, naiveRetries);
    }
}
