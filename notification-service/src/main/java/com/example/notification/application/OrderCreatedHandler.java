package com.example.notification.application;

import com.example.notification.domain.NotificationType;
import com.example.notification.inbox.InboxEvent;
import com.example.notification.inbox.InboxRepository;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.repository.NotificationRepository;
import com.example.notification.repository.OrderRecipientRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class OrderCreatedHandler {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("[A-Z]{3}");

    private final InboxRepository inboxRepository;
    private final OrderRecipientRepository orderRecipientRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationFactory notificationFactory;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transactionTemplate;

    public OrderCreatedHandler(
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

    public void handle(OrderEvent event, String rawMessage) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            validate(event);

            UUID orderId = event.payload().id();
            UUID customerId = event.payload().customerId();

            transactionTemplate.executeWithoutResult(status -> {
                InboxEvent inboxEvent = new InboxEvent(
                        event.eventId(),
                        event.eventType(),
                        event.aggregateType(),
                        event.aggregateId(),
                        rawMessage
                );
                if (!inboxRepository.tryInsert(inboxEvent)) {
                    meterRegistry.counter("notifications.inbox.duplicates").increment();
                    return;
                }

                NotificationDraft draft = notificationFactory.orderCreated(event);
                orderRecipientRepository.upsert(orderId, customerId);
                notificationRepository.create(
                        UUID.randomUUID(),
                        orderId,
                        null,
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
                    .tag("type", NotificationType.ORDER_CREATED.name())
                    .register(meterRegistry));
        }
    }

    private void validate(OrderEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("Invalid OrderCreated event envelope");
        }
        OrderEvent.Payload payload = event.payload();
        if (payload == null
                || payload.id() == null
                || payload.customerId() == null
                || !"PENDING".equals(payload.status())
                || payload.currency() == null
                || !CURRENCY_PATTERN.matcher(payload.currency()).matches()
                || payload.totalAmount() == null
                || payload.totalAmount().signum() < 0
                || payload.createdAt() == null
                || payload.items() == null) {
            throw new IllegalArgumentException("Invalid OrderCreated event payload");
        }
    }
}
