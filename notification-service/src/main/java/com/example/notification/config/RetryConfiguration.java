package com.example.notification.config;

import com.example.notification.domain.RetryPolicy;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
public class RetryConfiguration {

    @Bean
    @Qualifier("notificationRetryPolicy")
    RetryPolicy notificationRetryPolicy(
            @Value("${app.retry.base-delay:5s}") Duration baseDelay,
            @Value("${app.retry.max-delay:1h}") Duration maxDelay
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
