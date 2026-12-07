package com.iseonjwa.payment.pg.infrastructure;

import com.iseonjwa.payment.observability.PaymentMetrics;
import com.iseonjwa.payment.pg.application.PgCheckoutProfile;
import com.iseonjwa.payment.pg.application.PgClients;
import com.iseonjwa.payment.pg.application.PgFailoverPolicy;
import com.iseonjwa.payment.pg.application.PgRetryBudget;
import com.iseonjwa.payment.pg.application.PgRetryBudgets;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({PgProperties.class, PgFailoverProperties.class})
public class PgConfiguration {
    // Note: Mock 어댑터는 늘 만든다(빌링과 건너뛰기가 쓴다). 토스 어댑터는 시크릿 키가 있을 때만 만든다. provider가 mock이어도
    // 키가 있으면 만들어, 모드를 mock으로 되돌린 뒤에도 진행 중인 토스 결제를 조회할 수 있게 한다. 키 형식과 mock base-url은
    // PgProperties 바인딩에서 검사해 어긋나면 기동이 실패한다. 어댑터는 MeteredPgClient가 감싸서 돌려준다. 어댑터를 새로 더할 때도 같은 데코레이터로 감싼다.
    @Bean
    UnmeteredMockPg unmeteredMockPg(PgProperties properties, PgFailoverProperties failover) {
        // 전환을 켜면 연결 실패(요청 미전송)를 응답 유실과 나눠 알려 준다. 끄면 예전처럼 둘 다 CONNECTION_LOST다
        return new UnmeteredMockPg(MockPgAdapter.create(properties.mock().baseUrl(), properties.connectTimeout(),
                properties.readTimeout(), failover.enabled()));
    }

    @Bean
    PgClients pgClients(PgProperties properties, PgFailoverProperties failover, PaymentMetrics metrics,
            UnmeteredMockPg unmeteredMock) {
        var mock = new MeteredPgClient(unmeteredMock.client(), metrics);
        MeteredPgClient toss = null;
        if (properties.tossConfigured()) {
            var config = properties.toss();
            toss = new MeteredPgClient(TossPgAdapter.create(config.baseUrl(), config.secretKey(),
                    properties.connectTimeout(), properties.readTimeout()), metrics);
        }
        MeteredPgClient alt = null;
        if (failover.enabled()) {
            alt = new MeteredPgClient(MockPgAdapter.create(failover.altBaseUrl(), properties.connectTimeout(),
                    properties.readTimeout(), true), metrics);
        }
        return new ConfiguredPgClients(mock, toss, alt);
    }

    @Bean
    PgFailoverPolicy pgFailoverPolicy(PgFailoverProperties failover) {
        return failover.policy();
    }

    @Bean
    PgRetryBudgets pgRetryBudgets(PgFailoverProperties failover) {
        return new PgRetryBudgets(provider -> new PgRetryBudget(failover.budgetRatio(), failover.budgetWindow(),
                failover.budgetMinPerWindow(), System::currentTimeMillis));
    }

    @Bean
    PgCheckoutProfile pgCheckoutProfile(PgProperties properties) {
        var clientKey = switch (properties.provider()) {
            case MOCK -> null;
            case TOSS -> properties.toss().clientKey();
            // PgProperties가 MOCK_ALT를 서버 기본으로 받지 않는다
            case MOCK_ALT -> throw new IllegalStateException("MOCK_ALT는 서버 기본 PG가 될 수 없다");
        };
        return new PgCheckoutProfile(properties.provider(), clientKey, properties.mockBypassEnabled(),
                properties.failoverToMockEnabled());
    }
}
