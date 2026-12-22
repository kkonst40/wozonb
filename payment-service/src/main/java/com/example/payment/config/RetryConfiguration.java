package com.example.payment.config;

import com.example.payment.domain.RetryPolicy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class RetryConfiguration {

    @Bean
    @Qualifier("paymentRetryPolicy")
    RetryPolicy paymentRetryPolicy(
            @Value("${app.retry.base-delay:5s}") Duration baseDelay,
            @Value("${app.retry.max-delay:1h}") Duration maxDelay
    ) {
        return new RetryPolicy(baseDelay, maxDelay);
    }

    @Bean
    @Qualifier("paymentReconciliationRetryPolicy")
    RetryPolicy paymentReconciliationRetryPolicy(
            @Value("${app.retry.reconciliation-retry-base-delay:5s}") Duration baseDelay,
            @Value("${app.retry.reconciliation-retry-max-delay:1m}") Duration maxDelay
    ) {
        return new RetryPolicy(baseDelay, maxDelay);
    }

    @Bean
    @Qualifier("outboxRetryPolicy")
    RetryPolicy outboxRetryPolicy(
            @Value("${app.outbox.retry-base-delay:1s}") Duration baseDelay,
            @Value("${app.outbox.retry-max-delay:1m}") Duration maxDelay
    ) {
        return new RetryPolicy(baseDelay, maxDelay);
    }
}
