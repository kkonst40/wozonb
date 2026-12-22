package com.example.payment.application;

import com.example.payment.domain.CardExpiry;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMandateRules;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.inbox.InboxEvent;
import com.example.payment.inbox.InboxRepository;
import com.example.payment.messaging.contract.OrderEvent;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;

@Service
public class OrderCreatedHandler {

    private static final Pattern CURRENCY_PATTERN = Pattern.compile("[A-Z]{3}");

    private final InboxRepository inboxRepository;
    private final PaymentRepository paymentRepository;
    private final PaymentMethodRepository paymentMethodRepository;
    private final PaymentMandateRepository paymentMandateRepository;
    private final MeterRegistry meterRegistry;
    private final Duration chargeWindow;

    public OrderCreatedHandler(
            InboxRepository inboxRepository,
            PaymentRepository paymentRepository,
            PaymentMethodRepository paymentMethodRepository,
            PaymentMandateRepository paymentMandateRepository,
            MeterRegistry meterRegistry,
            @org.springframework.beans.factory.annotation.Value("${app.retry.max-duration:15m}")
            Duration chargeWindow
    ) {
        if (chargeWindow.isNegative() || chargeWindow.isZero()) {
            throw new IllegalArgumentException("Payment retry window must be positive");
        }
        this.inboxRepository = inboxRepository;
        this.paymentRepository = paymentRepository;
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentMandateRepository = paymentMandateRepository;
        this.meterRegistry = meterRegistry;
        this.chargeWindow = chargeWindow;
    }

    @Transactional
    public void handle(OrderEvent event, String rawMessage) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            validate(event);

            InboxEvent inboxEvent = new InboxEvent(
                    event.eventId(),
                    event.eventType(),
                    event.aggregateType(),
                    event.aggregateId(),
                    rawMessage
            );
            if (!inboxRepository.tryInsert(inboxEvent)) {
                meterRegistry.counter("payments.inbox.duplicates").increment();
                return;
            }

            ChargeContext context = resolveChargeContext(event);
            paymentRepository.createPending(
                    UUID.randomUUID(),
                    event.payload().id(),
                    event.eventId(),
                    event.payload().customerId(),
                    event.payload().totalAmount(),
                    event.payload().currency(),
                    "payment:" + event.eventId(),
                    context.paymentMethodId(),
                    context.paymentMethodToken(),
                    context.mandateId(),
                    context.networkTransactionId(),
                    context.paymentMethodId() == null ? null : MandateType.UNSCHEDULED.name(),
                    context.error(),
                    chargeWindow
            );
            meterRegistry.counter("payments.created", "currency", event.payload().currency()).increment();
            if (context.paymentMethodId() == null) {
                meterRegistry.counter("payments.created_without_payment_method").increment();
            }
        } finally {
            sample.stop(Timer.builder("payments.creation.duration").register(meterRegistry));
        }
    }

    private ChargeContext resolveChargeContext(OrderEvent event) {
        UUID paymentMethodId = event.payload().paymentMethodId();
        if (paymentMethodId == null) {
            return ChargeContext.failed("paymentMethodId is missing");
        }

        SavedPaymentMethod method = paymentMethodRepository
                .findByIdAndCustomerId(paymentMethodId, event.payload().customerId())
                .orElse(null);
        if (method == null) {
            return ChargeContext.failed("Payment method not found for customer");
        }
        if (method.status() != PaymentMethodStatus.ACTIVE) {
            return ChargeContext.failed("Payment method is not active");
        }
        Instant now = Instant.now();
        if (CardExpiry.isExpired(method.expMonth(), method.expYear(), now)) {
            return ChargeContext.failed("Payment card is expired");
        }

        PaymentMandate mandate = paymentMandateRepository
                .findActiveByPaymentMethodId(paymentMethodId)
                .orElse(null);
        if (mandate == null) {
            return ChargeContext.failed("Payment mandate is not active");
        }
        String mandateError = PaymentMandateRules.validateCharge(
                mandate,
                event.payload().totalAmount(),
                event.payload().currency(),
                now
        );
        if (mandateError != null) {
            return ChargeContext.failed(mandateError);
        }

        return new ChargeContext(
                method.id(),
                method.providerPaymentMethodId(),
                mandate.id(),
                mandate.initialNetworkTransactionId(),
                null
        );
    }

    private void validate(OrderEvent event) {
        OrderEvent.Payload payload = event.payload();
        if (payload == null
                || payload.id() == null
                || payload.customerId() == null
                || !"PENDING".equals(payload.status())
                || payload.currency() == null
                || !CURRENCY_PATTERN.matcher(payload.currency()).matches()
                || payload.totalAmount() == null
                || payload.totalAmount().signum() <= 0
                || payload.createdAt() == null
                || payload.items() == null) {
            throw new IllegalArgumentException("Invalid OrderCreated payload");
        }
    }

    private record ChargeContext(
            UUID paymentMethodId,
            String paymentMethodToken,
            UUID mandateId,
            String networkTransactionId,
            String error
    ) {
        private static ChargeContext failed(String reason) {
            return new ChargeContext(null, null, null, null, reason);
        }
    }
}
