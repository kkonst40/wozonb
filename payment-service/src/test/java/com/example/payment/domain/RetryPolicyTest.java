package com.example.payment.domain;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RetryPolicyTest {

    private final RetryPolicy retryPolicy = new RetryPolicy(Duration.ofSeconds(5), Duration.ofSeconds(60));

    @Test
    void doublesBackoffUntilMaximumDelay() {
        assertEquals(Duration.ofSeconds(5), retryPolicy.backoff(1));
        assertEquals(Duration.ofSeconds(10), retryPolicy.backoff(2));
        assertEquals(Duration.ofSeconds(20), retryPolicy.backoff(3));
        assertEquals(Duration.ofSeconds(40), retryPolicy.backoff(4));
        assertEquals(Duration.ofSeconds(60), retryPolicy.backoff(5));
        assertEquals(Duration.ofSeconds(60), retryPolicy.backoff(100));
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new RetryPolicy(Duration.ZERO, Duration.ofSeconds(1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RetryPolicy(Duration.ofSeconds(10), Duration.ofSeconds(5))
        );
    }

    @Test
    void nonPositiveAttemptCountHasNoDelay() {
        assertEquals(Duration.ZERO, retryPolicy.backoff(0));
        assertEquals(Duration.ZERO, retryPolicy.backoff(-10));
    }

    @Test
    void baseDelayEqualToMaximumNeverGrows() {
        RetryPolicy policy = new RetryPolicy(Duration.ofSeconds(5), Duration.ofSeconds(5));

        assertEquals(Duration.ofSeconds(5), policy.backoff(1));
        assertEquals(Duration.ofSeconds(5), policy.backoff(2));
        assertEquals(Duration.ofSeconds(5), policy.backoff(100));
    }

    @Test
    void veryLargeAttemptCountStaysAtMaximum() {
        assertEquals(Duration.ofSeconds(60), retryPolicy.backoff(Integer.MAX_VALUE));
    }
}
