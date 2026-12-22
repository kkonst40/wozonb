package com.example.product.application;

import com.example.product.domain.InventoryConflictEntity;
import com.example.product.domain.InventoryConflictReason;
import com.example.product.domain.ProcessedPaymentEventEntity;
import com.example.product.domain.ReservationStatus;
import com.example.product.messaging.contract.PaymentResultEvent;
import com.example.product.repository.InventoryConflictRepository;
import com.example.product.repository.ProcessedPaymentEventRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@Service
public class PaymentResultInventoryHandler {

    private static final Logger logger = LoggerFactory.getLogger(PaymentResultInventoryHandler.class);
    private static final Set<String> KNOWN_STATUSES = Set.of(
            "SUCCEEDED", "DECLINED", "FAILED", "TIMED_OUT"
    );

    private final InventoryReservationService inventoryReservationService;
    private final ProcessedPaymentEventRepository processedPaymentEventRepository;
    private final InventoryConflictRepository inventoryConflictRepository;
    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;

    public PaymentResultInventoryHandler(
            InventoryReservationService inventoryReservationService,
            ProcessedPaymentEventRepository processedPaymentEventRepository,
            InventoryConflictRepository inventoryConflictRepository,
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry
    ) {
        this.inventoryReservationService = inventoryReservationService;
        this.processedPaymentEventRepository = processedPaymentEventRepository;
        this.inventoryConflictRepository = inventoryConflictRepository;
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

            if (processedPaymentEventRepository.existsById(event.eventId())) {
                outcome = Outcome.DUPLICATE;
                return;
            }

            if ("SUCCEEDED".equals(event.status())) {
                outcome = handleSucceeded(event);
            } else {
                outcome = handleFailed(event);
            }
            saveProcessed(event);
        } finally {
            if (outcome != null) {
                meterRegistry.counter(
                        "products.inventory.payment.results",
                        "status", status,
                        "outcome", outcome.tag()
                ).increment();
                sample.stop(Timer.builder("products.inventory.payment.duration")
                        .tag("outcome", outcome.tag())
                        .register(meterRegistry));
            }
        }
    }

    private Outcome handleSucceeded(PaymentResultEvent event) {
        try {
            inventoryReservationService.confirm(event.orderId());
            return Outcome.CONFIRMED;
        } catch (ReservationNotFoundException exception) {
            recordConflict(event, InventoryConflictReason.RESERVATION_NOT_FOUND);
            return Outcome.CONFLICT;
        } catch (ReservationConflictException exception) {
            if (exception.getStatus() == ReservationStatus.EXPIRED) {
                return handleLateSuccess(event);
            }
            InventoryConflictReason reason = exception.getStatus() == ReservationStatus.RELEASED
                    ? InventoryConflictReason.SUCCEEDED_AFTER_RELEASE
                    : InventoryConflictReason.OTHER;
            recordConflict(event, reason);
            return Outcome.CONFLICT;
        }
    }

    private Outcome handleLateSuccess(PaymentResultEvent event) {
        try {
            inventoryReservationService.confirmLate(event.orderId());
            return Outcome.LATE_CONFIRMED;
        } catch (InsufficientStockException exception) {
            recordConflict(event, InventoryConflictReason.INSUFFICIENT_STOCK_AFTER_EXPIRY);
            return Outcome.CONFLICT;
        } catch (ReservationNotFoundException exception) {
            recordConflict(event, InventoryConflictReason.RESERVATION_NOT_FOUND);
            return Outcome.CONFLICT;
        } catch (ReservationConflictException exception) {
            recordConflict(event, InventoryConflictReason.SUCCEEDED_AFTER_RELEASE);
            return Outcome.CONFLICT;
        }
    }

    private Outcome handleFailed(PaymentResultEvent event) {
        try {
            inventoryReservationService.release(event.orderId());
            return Outcome.RELEASED;
        } catch (ReservationNotFoundException exception) {
            logger.info("Payment result for order {} has no stock reservation", event.orderId());
            return Outcome.MISSING;
        } catch (ReservationConflictException exception) {
            InventoryConflictReason reason = exception.getStatus() == ReservationStatus.CONFIRMED
                    ? InventoryConflictReason.FAILED_AFTER_CONFIRMED
                    : InventoryConflictReason.OTHER;
            recordConflict(event, reason);
            return Outcome.CONFLICT;
        }
    }

    private void recordConflict(PaymentResultEvent event, InventoryConflictReason reason) {
        inventoryConflictRepository.save(new InventoryConflictEntity(
                UUID.randomUUID(),
                event.eventId(),
                event.orderId(),
                event.paymentId(),
                event.status(),
                event.eventType(),
                reason,
                serialize(event),
                Instant.now()
        ));
        meterRegistry.counter(
                "products.inventory.conflicts",
                "reason", reason.name()
        ).increment();
        logger.error(
                "Inventory conflict: eventId={}, orderId={}, paymentId={}, status={}, reason={}",
                event.eventId(),
                event.orderId(),
                event.paymentId(),
                event.status(),
                reason
        );
    }

    private void saveProcessed(PaymentResultEvent event) {
        processedPaymentEventRepository.save(new ProcessedPaymentEventEntity(
                event.eventId(),
                event.orderId(),
                Instant.now()
        ));
    }

    private String serialize(PaymentResultEvent event) {
        try {
            return jsonMapper.writeValueAsString(event);
        } catch (JacksonException exception) {
            throw new IllegalStateException("Could not serialize inventory conflict", exception);
        }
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
            throw new PermanentInventoryEventException("Payment amount must not be negative");
        }
        if (!event.currency().matches("[A-Z]{3}")) {
            throw new PermanentInventoryEventException(
                    "Payment currency must be a three-letter uppercase code"
            );
        }
        if (!switch (event.eventType()) {
            case "PaymentSucceeded" -> "SUCCEEDED".equals(event.status());
            case "PaymentFailed" -> "DECLINED".equals(event.status()) || "FAILED".equals(event.status());
            case "PaymentTimedOut" -> "TIMED_OUT".equals(event.status());
            default -> false;
        }) {
            throw new PermanentInventoryEventException("Payment event type and status do not match");
        }
    }

    private <T> T require(T value, String message) {
        if (value == null) {
            throw new PermanentInventoryEventException(message);
        }
        return value;
    }

    private enum Outcome {
        CONFIRMED("confirmed"),
        LATE_CONFIRMED("late_confirmed"),
        RELEASED("released"),
        DUPLICATE("duplicate"),
        MISSING("missing"),
        CONFLICT("conflict"),
        INVALID("invalid");

        private final String tag;

        Outcome(String tag) {
            this.tag = tag;
        }

        String tag() {
            return tag;
        }
    }
}
