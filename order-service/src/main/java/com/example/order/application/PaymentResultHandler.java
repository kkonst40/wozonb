package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.inbox.PaymentConflictEntity;
import com.example.order.inbox.PaymentConflictRepository;
import com.example.order.inbox.ProcessedPaymentEventEntity;
import com.example.order.inbox.ProcessedPaymentEventRepository;
import com.example.order.messaging.contract.PaymentResultEvent;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class PaymentResultHandler {

    private static final Logger logger = LoggerFactory.getLogger(PaymentResultHandler.class);
    private static final Set<String> KNOWN_STATUSES = Set.of(
            "SUCCEEDED", "DECLINED", "FAILED", "TIMED_OUT"
    );

    private final OrderRepository orderRepository;
    private final ProcessedPaymentEventRepository processedEventRepository;
    private final PaymentConflictRepository paymentConflictRepository;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;

    public PaymentResultHandler(
            OrderRepository orderRepository,
            ProcessedPaymentEventRepository processedEventRepository,
            PaymentConflictRepository paymentConflictRepository,
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry
    ) {
        this.orderRepository = orderRepository;
        this.processedEventRepository = processedEventRepository;
        this.paymentConflictRepository = paymentConflictRepository;
        this.jsonMapper = jsonMapper;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public void handle(PaymentResultEvent event) {
        String status = metricStatus(event);
        Outcome outcome = null;
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            outcome = Outcome.INVALID;
            validate(event);
            outcome = null;

            if (processedEventRepository.existsById(event.eventId())) {
                outcome = Outcome.DUPLICATE;
                return;
            }

            Optional<OrderEntity> maybeOrder = orderRepository.findById(event.orderId());
            if (maybeOrder.isEmpty()) {
                outcome = Outcome.UNKNOWN_ORDER;
                throw new PermanentPaymentResultException(
                        "Payment result references unknown order " + event.orderId()
                );
            }
            OrderEntity order = maybeOrder.get();

            if (event.customerId() != null
                    && !event.customerId().equals(order.getCustomerId())) {
                outcome = Outcome.MISMATCH;
                throw new PermanentPaymentResultException(
                        "Payment customer does not match order " + event.orderId()
                );
            }
            if (order.getTotalAmount().compareTo(event.amount()) != 0
                    || !order.getCurrency().equals(event.currency())) {
                outcome = Outcome.MISMATCH;
                throw new PermanentPaymentResultException(
                        "Payment amount or currency does not match order " + event.orderId()
                );
            }

            if ("TIMED_OUT".equals(event.status())) {
                outcome = handleTimedOut(event, order);
                return;
            }

            OrderStatus targetStatus = switch (event.status()) {
                case "SUCCEEDED" -> OrderStatus.CONFIRMED;
                case "DECLINED", "FAILED" -> OrderStatus.CANCELLED;
                default -> {
                    outcome = Outcome.INVALID;
                    throw new PermanentPaymentResultException("Unsupported payment status " + event.status());
                }
            };

            if (order.getStatus() == targetStatus) {
                saveProcessed(event);
                outcome = Outcome.ALREADY_TERMINAL;
                return;
            }

            if (order.getStatus() != OrderStatus.PENDING) {
                recordConflict(event, order.getStatus(), targetStatus);
                saveProcessed(event);
                outcome = Outcome.CONFLICT;
                return;
            }

            int updated = orderRepository.transitionIfPending(
                    event.orderId(),
                    OrderStatus.PENDING,
                    targetStatus,
                    Instant.now()
            );
            if (updated == 1) {
                saveProcessed(event);
                outcome = targetStatus == OrderStatus.CONFIRMED ? Outcome.CONFIRMED : Outcome.CANCELLED;
                return;
            }

            OrderStatus currentStatus = orderRepository.findStatusById(event.orderId())
                    .orElseThrow(() -> new PermanentPaymentResultException(
                            "Payment result references unknown order " + event.orderId()
                    ));
            if (currentStatus == targetStatus) {
                saveProcessed(event);
                outcome = Outcome.ALREADY_TERMINAL;
                return;
            }
            if (currentStatus == OrderStatus.PENDING) {
                throw new IllegalStateException("Could not transition pending order " + event.orderId());
            }
            recordConflict(event, currentStatus, targetStatus);
            saveProcessed(event);
            outcome = Outcome.CONFLICT;
        } finally {
            if (outcome != null) {
                meterRegistry.counter(
                        "orders.payment.results",
                        "status", status,
                        "outcome", outcome.tag()
                ).increment();
                sample.stop(Timer.builder("orders.payment.result.duration")
                        .tag("outcome", outcome.tag())
                        .register(meterRegistry));
            }
        }
    }

    private Outcome handleTimedOut(PaymentResultEvent event, OrderEntity order) {
        if (order.getStatus() != OrderStatus.PENDING) {
            saveProcessed(event);
            return Outcome.ALREADY_TERMINAL;
        }
        int updated = orderRepository.transitionIfPendingWithReason(
                event.orderId(),
                OrderStatus.PENDING,
                OrderStatus.CANCELLED,
                "PAYMENT_TIMEOUT",
                Instant.now()
        );
        if (updated == 1) {
            saveProcessed(event);
            return Outcome.TIMED_OUT;
        }
        OrderStatus currentStatus = orderRepository.findStatusById(event.orderId())
                .orElseThrow(() -> new PermanentPaymentResultException(
                        "Payment result references unknown order " + event.orderId()
                ));
        if (currentStatus == OrderStatus.PENDING) {
            throw new IllegalStateException("Could not transition pending order " + event.orderId());
        }
        saveProcessed(event);
        return Outcome.ALREADY_TERMINAL;
    }

    private void recordConflict(PaymentResultEvent event, OrderStatus currentStatus, OrderStatus targetStatus) {
        PaymentConflictReason reason = conflictReason(currentStatus, event.status());
        PaymentConflictEntity conflict = new PaymentConflictEntity(
                UUID.randomUUID(),
                event.eventId(),
                event.orderId(),
                event.paymentId(),
                currentStatus,
                event.status(),
                event.eventType(),
                event.amount(),
                event.currency(),
                reason,
                serialize(event),
                Instant.now()
        );
        paymentConflictRepository.save(conflict);
        meterRegistry.counter(
                "orders.payment.conflicts",
                "reason", reason.name(),
                "current_status", currentStatus.name(),
                "incoming_status", event.status()
        ).increment();
        logger.error(
                "Payment result conflict: eventId={}, orderId={}, paymentId={}, currentStatus={}, incomingStatus={}, targetStatus={}, reason={}",
                event.eventId(),
                event.orderId(),
                event.paymentId(),
                currentStatus,
                event.status(),
                targetStatus,
                reason
        );
    }

    private PaymentConflictReason conflictReason(OrderStatus currentStatus, String incomingStatus) {
        if (currentStatus == OrderStatus.CANCELLED && "SUCCEEDED".equals(incomingStatus)) {
            return PaymentConflictReason.SUCCEEDED_AFTER_CANCELLED;
        }
        if (currentStatus == OrderStatus.CONFIRMED
                && ("DECLINED".equals(incomingStatus) || "FAILED".equals(incomingStatus))) {
            return PaymentConflictReason.FAILED_AFTER_CONFIRMED;
        }
        return PaymentConflictReason.OTHER_TERMINAL_CONFLICT;
    }

    private String serialize(PaymentResultEvent event) {
        try {
            return jsonMapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize payment conflict", exception);
        }
    }

    private void saveProcessed(PaymentResultEvent event) {
        processedEventRepository.save(new ProcessedPaymentEventEntity(
                event.eventId(),
                event.orderId(),
                Instant.now()
        ));
    }

    private String metricStatus(PaymentResultEvent event) {
        if (event == null || event.status() == null || !KNOWN_STATUSES.contains(event.status())) {
            return "UNKNOWN";
        }
        return event.status();
    }

    private void validate(PaymentResultEvent event) {
        require(event, "Payment result event must not be null");
        require(event.eventId(), "eventId must not be null");
        require(event.paymentId(), "paymentId must not be null");
        require(event.orderId(), "orderId must not be null");
        require(event.amount(), "amount must not be null");
        require(event.eventType(), "eventType must not be null");
        require(event.status(), "status must not be null");
        require(event.currency(), "currency must not be null");
        require(event.occurredAt(), "occurredAt must not be null");
        if (event.amount().signum() < 0) {
            throw new PermanentPaymentResultException("Payment amount must not be negative");
        }
        if (!event.currency().matches("[A-Z]{3}")) {
            throw new PermanentPaymentResultException(
                    "Payment currency must be a three-letter uppercase code"
            );
        }
        if (!switch (event.eventType()) {
            case "PaymentSucceeded" -> "SUCCEEDED".equals(event.status());
            case "PaymentFailed" -> "DECLINED".equals(event.status()) || "FAILED".equals(event.status());
            case "PaymentTimedOut" -> "TIMED_OUT".equals(event.status());
            default -> false;
        }) {
            throw new PermanentPaymentResultException("Payment event type and status do not match");
        }
    }

    private <T> T require(T value, String message) {
        if (value == null) {
            throw new PermanentPaymentResultException(message);
        }
        return value;
    }

    private enum Outcome {
        CONFIRMED("confirmed"),
        CANCELLED("cancelled"),
        TIMED_OUT("timed_out"),
        DUPLICATE("duplicate"),
        ALREADY_TERMINAL("already_terminal"),
        CONFLICT("conflict"),
        INVALID("invalid"),
        UNKNOWN_ORDER("unknown_order"),
        MISMATCH("mismatch");

        private final String tag;

        Outcome(String tag) {
            this.tag = tag;
        }

        String tag() {
            return tag;
        }
    }
}
