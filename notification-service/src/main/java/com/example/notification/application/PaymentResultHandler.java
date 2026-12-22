package com.example.notification.application;

import com.example.notification.domain.NotificationType;
import com.example.notification.inbox.InboxEvent;
import com.example.notification.inbox.InboxRepository;
import com.example.notification.messaging.contract.PaymentResultEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.OrderRecipientRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class PaymentResultHandler {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("[A-Z]{3}");
    private static final Set<String> KNOWN_STATUSES = Set.of(
            "SUCCEEDED", "DECLINED", "FAILED", "TIMED_OUT"
    );

    private final InboxRepository inboxRepository;
    private final OrderRecipientRepository orderRecipientRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationFactory notificationFactory;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transactionTemplate;

    public PaymentResultHandler(
            InboxRepository inboxRepository,
            OrderRecipientRepository orderRecipientRepository,
            NotificationRepository notificationRepository,
            NotificationFactory notificationFactory,
            MeterRegistry meterRegistry,
            TransactionTemplate transactionTemplate
    ) {
        this.inboxRepository = inboxRepository;
        this.orderRecipientRepository = orderRecipientRepository;
        this.notificationRepository = notificationRepository;
        this.notificationFactory = notificationFactory;
        this.meterRegistry = meterRegistry;
        this.transactionTemplate = transactionTemplate;
    }

    public void handle(PaymentResultEvent event, String rawMessage) {
        String status = metricStatus(event);
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            validate(event);

            transactionTemplate.executeWithoutResult(txStatus -> {
                InboxEvent inboxEvent = new InboxEvent(
                        event.eventId(),
                        event.eventType(),
                        "Payment",
                        event.paymentId(),
                        rawMessage
                );
                if (!inboxRepository.tryInsert(inboxEvent)) {
                    meterRegistry.counter("notifications.inbox.duplicates").increment();
                    return;
                }

                UUID customerId = event.customerId() != null
                        ? event.customerId()
                        : orderRecipientRepository.findCustomerId(event.orderId()).orElse(null);
                NotificationDraft draft = notificationFactory.paymentResult(event, customerId);

                notificationRepository.create(
                        UUID.randomUUID(),
                        event.orderId(),
                        event.paymentId(),
                        customerId,
                        event.eventId(),
                        "notification:" + event.eventId(),
                        draft.channel(),
                        draft.type(),
                        draft.recipient(),
                        draft.subject(),
                        draft.body()
                );
                meterRegistry.counter(
                        "notifications.created",
                        "type", draft.type().name()
                ).increment();
            });
        } finally {
            sample.stop(Timer.builder("notifications.creation.duration")
                    .tag("type", metricType(status))
                    .register(meterRegistry));
        }
    }

    private String metricStatus(PaymentResultEvent event) {
        if (event == null || event.status() == null || !KNOWN_STATUSES.contains(event.status())) {
            return "UNKNOWN";
        }
        return event.status();
    }

    private String metricType(String status) {
        return switch (status) {
            case "SUCCEEDED" -> NotificationType.PAYMENT_SUCCEEDED.name();
            case "DECLINED", "FAILED" -> NotificationType.PAYMENT_FAILED.name();
            case "TIMED_OUT" -> NotificationType.PAYMENT_TIMED_OUT.name();
            default -> "UNKNOWN";
        };
    }

    private void validate(PaymentResultEvent event) {
        Objects.requireNonNull(event, "Payment result event must not be null");
        Objects.requireNonNull(event.amount(), "amount must not be null");
        Objects.requireNonNull(event.eventType(), "eventType must not be null");
        Objects.requireNonNull(event.status(), "status must not be null");
        Objects.requireNonNull(event.currency(), "currency must not be null");
        if (event.amount().signum() < 0) {
            throw new IllegalArgumentException("Payment amount must not be negative");
        }
        if (!CURRENCY_PATTERN.matcher(event.currency()).matches()) {
            throw new IllegalArgumentException("Payment currency must be a three-letter uppercase code");
        }
        if (!switch (event.eventType()) {
            case "PaymentSucceeded" -> "SUCCEEDED".equals(event.status());
            case "PaymentFailed" -> "DECLINED".equals(event.status()) || "FAILED".equals(event.status());
            case "PaymentTimedOut" -> "TIMED_OUT".equals(event.status());
            default -> false;
        }) {
            throw new IllegalArgumentException("Payment event type and status do not match");
        }
    }
}
