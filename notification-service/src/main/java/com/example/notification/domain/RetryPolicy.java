package com.example.notification.domain;

import java.time.Duration;

public class RetryPolicy {

    private final Duration baseDelay;
    private final Duration maxDelay;

    public RetryPolicy(Duration baseDelay, Duration maxDelay) {
        if (baseDelay.isNegative() || baseDelay.isZero() || maxDelay.compareTo(baseDelay) < 0) {
            throw new IllegalArgumentException("Invalid retry backoff configuration");
        }
        this.baseDelay = baseDelay;
        this.maxDelay = maxDelay;
    }

    public Duration backoff(int attemptCount) {
        if (attemptCount <= 0) {
            return Duration.ZERO;
        }
        long delayMillis = baseDelay.toMillis();
        long maxDelayMillis = maxDelay.toMillis();
        for (int attempt = 1; attempt < attemptCount && delayMillis < maxDelayMillis; attempt++) {
            delayMillis = delayMillis > maxDelayMillis / 2 ? maxDelayMillis : delayMillis * 2;
        }
        return Duration.ofMillis(Math.min(delayMillis, maxDelayMillis));
    }
}
