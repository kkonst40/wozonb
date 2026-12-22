package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.RetryPolicy;
import com.example.notification.gateway.NotificationDeliveryResult;
import com.example.notification.outbox.NotificationOutboxRepository;
import com.example.notification.repository.NotificationRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationProcessingService {

    private static final String REASON_PERMANENT_ERROR = "permanent_error";
    private static final String REASON_RETRIES_EXHAUSTED = "retries_exhausted";
    private static final String REASON_LEASE_EXPIRED = "lease_expired";

    private final NotificationRepository notificationRepository;
    private final NotificationOutboxRepository outboxRepository;
    private final NotificationEventFactory eventFactory;
    private final RetryPolicy retryPolicy;
    private final MeterRegistry meterRegistry;
    private final int maxAttempts;
    private final Duration processingLease;
    private final int batchSize;

    public NotificationProcessingService(
            NotificationRepository notificationRepository,
            NotificationOutboxRepository outboxRepository,
            NotificationEventFactory eventFactory,
            @Qualifier("notificationRetryPolicy") RetryPolicy retryPolicy,
            MeterRegistry meterRegistry,
            @Value("${app.retry.max-attempts:10}") int maxAttempts,
            @Value("${app.retry.processing-lease:2m}") Duration processingLease,
            @Value("${app.retry.batch-size:20}") int batchSize
    ) {
        if (maxAttempts < 1
                || processingLease.isNegative() || processingLease.isZero()
                || batchSize < 1) {
            throw new IllegalArgumentException("Invalid notification processing configuration");
        }
        this.notificationRepository = notificationRepository;
        this.outboxRepository = outboxRepository;
        this.eventFactory = eventFactory;
        this.retryPolicy = retryPolicy;
        this.meterRegistry = meterRegistry;
        this.maxAttempts = maxAttempts;
        this.processingLease = processingLease;
        this.batchSize = batchSize;
    }

    @Transactional
    public List<NotificationAttempt> claimDueNotifications() {
        List<NotificationAttempt> exhaustedAttempts =
                notificationRepository.failExpiredProcessing(maxAttempts, processingLease);
        if (!exhaustedAttempts.isEmpty()) {
            meterRegistry.counter("notifications.processing.lease_expired")
                    .increment(exhaustedAttempts.size());
        }
        for (NotificationAttempt attempt : exhaustedAttempts) {
            outboxRepository.enqueue(eventFactory.failed(attempt, attempt.lastError()));
            meterRegistry.counter(
                    "notifications.processing.completed",
                    "status", NotificationStatus.FAILED.name()
            ).increment();
            meterRegistry.counter(
                    "notifications.processing.failed",
                    "reason", REASON_LEASE_EXPIRED
            ).increment();
        }

        List<NotificationAttempt> claimed = notificationRepository.claimDueNotifications(
                maxAttempts,
                processingLease,
                batchSize
        );
        meterRegistry.counter("notifications.processing.claimed").increment(claimed.size());
        return claimed;
    }

    @Transactional
    public void complete(NotificationAttempt attempt, NotificationDeliveryResult deliveryResult) {
        NotificationStatus status = switch (deliveryResult) {
            case ACCEPTED -> NotificationStatus.ACCEPTED;
            case DELIVERED -> NotificationStatus.SENT;
        };
        int updated = status == NotificationStatus.ACCEPTED
                ? notificationRepository.markAccepted(
                        attempt.notificationId(),
                        attempt.attemptCount()
                )
                : notificationRepository.markSent(
                        attempt.notificationId(),
                        attempt.attemptCount()
                );
        requireUpdated(updated, attempt.notificationId());

        if (status == NotificationStatus.ACCEPTED) {
            outboxRepository.enqueue(eventFactory.accepted(attempt));
        } else {
            outboxRepository.enqueue(eventFactory.sent(attempt));
        }
        meterRegistry.counter(
                "notifications.processing.completed",
                "status", status.name()
        ).increment();
    }

    /**
     * @return {@code true} when retries are exhausted and the notification became terminal {@code FAILED}
     */
    @Transactional
    public boolean retry(NotificationAttempt attempt, String error) {
        boolean exhausted = attempt.attemptCount() >= maxAttempts;
        NotificationStatus status = exhausted ? NotificationStatus.FAILED : NotificationStatus.PENDING;
        Instant nextAttemptAt = Instant.now().plus(retryPolicy.backoff(attempt.attemptCount()));

        requireUpdated(
                notificationRepository.scheduleRetry(
                        attempt.notificationId(),
                        attempt.attemptCount(),
                        status,
                        nextAttemptAt,
                        error
                ),
                attempt.notificationId()
        );
        if (exhausted) {
            outboxRepository.enqueue(eventFactory.failed(attempt, error));
            meterRegistry.counter(
                    "notifications.processing.completed",
                    "status", NotificationStatus.FAILED.name()
            ).increment();
            meterRegistry.counter(
                    "notifications.processing.failed",
                    "reason", REASON_RETRIES_EXHAUSTED
            ).increment();
        } else {
            meterRegistry.counter("notifications.retry.scheduled").increment();
        }
        return exhausted;
    }

    @Transactional
    public void fail(NotificationAttempt attempt, String error) {
        requireUpdated(
                notificationRepository.markFailed(
                        attempt.notificationId(),
                        attempt.attemptCount(),
                        error
                ),
                attempt.notificationId()
        );
        outboxRepository.enqueue(eventFactory.failed(attempt, error));
        meterRegistry.counter(
                "notifications.processing.completed",
                "status", NotificationStatus.FAILED.name()
        ).increment();
        meterRegistry.counter(
                "notifications.processing.failed",
                "reason", REASON_PERMANENT_ERROR
        ).increment();
    }

    @Transactional
    public boolean renewLease(NotificationAttempt attempt) {
        int updated = notificationRepository.renewLease(
                attempt.notificationId(),
                attempt.attemptCount()
        );
        if (updated != 1) {
            meterRegistry.counter("notifications.processing.lease_lost").increment();
            return false;
        }
        return true;
    }

    @Transactional
    public void renewRemainingLeases(List<NotificationAttempt> attempts) {
        if (attempts.isEmpty()) {
            return;
        }
        notificationRepository.renewLeases(attempts);
    }

    private void requireUpdated(int updated, UUID notificationId) {
        if (updated != 1) {
            throw new IllegalStateException(
                    "Notification is no longer claimed for processing: " + notificationId
            );
        }
    }
}
