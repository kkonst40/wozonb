package com.example.notification.application;

import com.example.notification.domain.NotificationAttempt;
import com.example.notification.gateway.NotificationDeliveryResult;
import com.example.notification.gateway.NotificationGateway;
import com.example.notification.gateway.NotificationMessage;
import com.example.notification.gateway.PermanentNotificationException;
import com.example.notification.gateway.TransientNotificationException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class NotificationDispatchWorker {

    private static final Logger logger = LoggerFactory.getLogger(NotificationDispatchWorker.class);

    private final NotificationProcessingService notificationProcessingService;
    private final NotificationGateway notificationGateway;
    private final MeterRegistry meterRegistry;

    public NotificationDispatchWorker(
            NotificationProcessingService notificationProcessingService,
            NotificationGateway notificationGateway,
            MeterRegistry meterRegistry
    ) {
        this.notificationProcessingService = notificationProcessingService;
        this.notificationGateway = notificationGateway;
        this.meterRegistry = meterRegistry;
    }

    @Scheduled(fixedDelayString = "${app.retry.poll-interval:1s}")
    public void processDueNotifications() {
        List<NotificationAttempt> claimed = notificationProcessingService.claimDueNotifications();
        for (int index = 0; index < claimed.size(); index++) {
            NotificationAttempt attempt = claimed.get(index);
            Timer.Sample attemptSample = Timer.start(meterRegistry);
            String attemptOutcome = null;
            String gatewayResult = null;
            try {
                if (!notificationProcessingService.renewLease(attempt)) {
                    attemptOutcome = "lease_lost";
                    logger.warn(
                            "Notification {} lease lost before dispatch; skipping attempt {}",
                            attempt.notificationId(),
                            attempt.attemptCount()
                    );
                    continue;
                }
                if (index + 1 < claimed.size()) {
                    notificationProcessingService.renewRemainingLeases(
                            claimed.subList(index + 1, claimed.size())
                    );
                }

                Timer.Sample gatewaySample = Timer.start(meterRegistry);
                try {
                    NotificationDeliveryResult deliveryResult = notificationGateway.send(
                            new NotificationMessage(
                                    attempt.notificationId(),
                                    attempt.orderId(),
                                    attempt.customerId(),
                                    attempt.channel(),
                                    attempt.type(),
                                    attempt.recipient(),
                                    attempt.subject(),
                                    attempt.body()
                            ),
                            "notification:" + attempt.notificationId()
                    );
                    gatewayResult = deliveryResult.name().toLowerCase();
                    notificationProcessingService.complete(attempt, deliveryResult);
                    attemptOutcome = deliveryResult.name().toLowerCase();
                } catch (TransientNotificationException exception) {
                    gatewayResult = "transient_error";
                    boolean exhausted = notificationProcessingService.retry(attempt, exception.getMessage());
                    attemptOutcome = exhausted ? "failed" : "retried";
                    logger.warn(
                            "Notification {} delivery attempt {} failed; next retry scheduled",
                            attempt.notificationId(),
                            attempt.attemptCount(),
                            exception
                    );
                } catch (PermanentNotificationException exception) {
                    gatewayResult = "permanent_error";
                    notificationProcessingService.fail(attempt, exception.getMessage());
                    attemptOutcome = "failed";
                    logger.error(
                            "Notification {} permanently rejected by gateway",
                            attempt.notificationId(),
                            exception
                    );
                } catch (Exception exception) {
                    attemptOutcome = "failed";
                    logger.error("Unexpected gateway error for notification {}", attempt.notificationId(), exception);
                } finally {
                    if (gatewayResult != null) {
                        recordGateway(gatewayResult, gatewaySample);
                    }
                }
            } catch (Exception exception) {
                attemptOutcome = "failed";
                logger.error("Unexpected error processing notification {}", attempt.notificationId(), exception);
            } finally {
                attemptSample.stop(Timer.builder("notifications.processing.attempt.duration")
                        .tag("outcome", attemptOutcome == null ? "failed" : attemptOutcome)
                        .register(meterRegistry));
            }
        }
    }

    private void recordGateway(String result, Timer.Sample sample) {
        sample.stop(Timer.builder("notifications.gateway.request.duration")
                .tag("result", result)
                .register(meterRegistry));
        meterRegistry.counter("notifications.gateway.requests", "result", result).increment();
    }
}
