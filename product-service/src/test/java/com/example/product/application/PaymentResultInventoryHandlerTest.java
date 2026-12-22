package com.example.product.application;

import com.example.product.domain.InventoryConflictEntity;
import com.example.product.domain.InventoryConflictReason;
import com.example.product.domain.ProcessedPaymentEventEntity;
import com.example.product.domain.ReservationStatus;
import com.example.product.messaging.contract.PaymentResultEvent;
import com.example.product.repository.InventoryConflictRepository;
import com.example.product.repository.ProcessedPaymentEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PaymentResultInventoryHandlerTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();

    private final InventoryReservationService inventoryReservationService =
            mock(InventoryReservationService.class);
    private final ProcessedPaymentEventRepository processedPaymentEventRepository =
            mock(ProcessedPaymentEventRepository.class);
    private final InventoryConflictRepository inventoryConflictRepository =
            mock(InventoryConflictRepository.class);
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final MeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentResultInventoryHandler handler = new PaymentResultInventoryHandler(
            inventoryReservationService,
            processedPaymentEventRepository,
            inventoryConflictRepository,
            jsonMapper,
            meterRegistry
    );

    @BeforeEach
    void defaultStubs() {
        when(processedPaymentEventRepository.existsById(any())).thenReturn(false);
    }

    @Test
    void confirmsActiveReservationAndMarksEventProcessed() {
        PaymentResultEvent event = succeededEvent();

        handler.handle(event);

        verify(inventoryReservationService).confirm(ORDER_ID);
        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        verifyNoInteractions(inventoryConflictRepository);
        assertEquals(1.0, paymentResultsCounter("SUCCEEDED", "confirmed").count());
        assertEquals(1L, meterRegistry.get("products.inventory.payment.duration")
                .tag("outcome", "confirmed")
                .timer()
                .count());
    }

    @Test
    void ignoresDuplicateEventWithoutTouchingReservation() {
        PaymentResultEvent event = succeededEvent();
        when(processedPaymentEventRepository.existsById(EVENT_ID)).thenReturn(true);

        handler.handle(event);

        verifyNoInteractions(inventoryReservationService, inventoryConflictRepository);
        verify(processedPaymentEventRepository, never()).save(any());
        assertEquals(1.0, paymentResultsCounter("SUCCEEDED", "duplicate").count());
    }

    @Test
    void recordsConflictWhenReservationMissingOnSuccess() {
        PaymentResultEvent event = succeededEvent();
        doThrow(new ReservationNotFoundException(ORDER_ID))
                .when(inventoryReservationService).confirm(ORDER_ID);

        handler.handle(event);

        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertConflictRecorded(event, InventoryConflictReason.RESERVATION_NOT_FOUND);
        assertEquals(1.0, paymentResultsCounter("SUCCEEDED", "conflict").count());
    }

    @Test
    void recordsConflictWhenSuccessArrivesAfterRelease() {
        PaymentResultEvent event = succeededEvent();
        doThrow(new ReservationConflictException(ORDER_ID, ReservationStatus.RELEASED))
                .when(inventoryReservationService).confirm(ORDER_ID);

        handler.handle(event);

        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertConflictRecorded(event, InventoryConflictReason.SUCCEEDED_AFTER_RELEASE);
    }

    @Test
    void lateConfirmsExpiredReservation() {
        PaymentResultEvent event = succeededEvent();
        doThrow(new ReservationConflictException(ORDER_ID, ReservationStatus.EXPIRED))
                .when(inventoryReservationService).confirm(ORDER_ID);

        handler.handle(event);

        verify(inventoryReservationService).confirmLate(ORDER_ID);
        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        verifyNoInteractions(inventoryConflictRepository);
        assertEquals(1.0, paymentResultsCounter("SUCCEEDED", "late_confirmed").count());
    }

    @Test
    void recordsConflictWhenLateConfirmationCannotBeFulfilled() {
        PaymentResultEvent event = succeededEvent();
        doThrow(new ReservationConflictException(ORDER_ID, ReservationStatus.EXPIRED))
                .when(inventoryReservationService).confirm(ORDER_ID);
        doThrow(new InsufficientStockException(List.of(
                new InsufficientStockException.StockShortage(UUID.randomUUID(), 2, 1)
        ))).when(inventoryReservationService).confirmLate(ORDER_ID);

        handler.handle(event);

        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertConflictRecorded(event, InventoryConflictReason.INSUFFICIENT_STOCK_AFTER_EXPIRY);
    }

    @Test
    void releasesReservationOnDeclinedAndFailedPayments() {
        for (String status : List.of("DECLINED", "FAILED")) {
            PaymentResultEvent event = failedEvent(UUID.randomUUID(), status);

            handler.handle(event);

            verify(inventoryReservationService).release(event.orderId());
            assertEquals(1.0, paymentResultsCounter(status, "released").count());
        }
        verify(processedPaymentEventRepository, org.mockito.Mockito.times(2))
                .save(any(ProcessedPaymentEventEntity.class));
        verifyNoInteractions(inventoryConflictRepository);
    }

    @Test
    void releasesReservationOnTimedOutPayments() {
        PaymentResultEvent event = timedOutEvent(UUID.randomUUID());

        handler.handle(event);

        verify(inventoryReservationService).release(event.orderId());
        assertEquals(1.0, paymentResultsCounter("TIMED_OUT", "released").count());
        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        verifyNoInteractions(inventoryConflictRepository);
    }

    @Test
    void treatsMissingReservationOnFailedPaymentAsMissingOutcome() {
        PaymentResultEvent event = failedEvent(UUID.randomUUID(), "DECLINED");
        doThrow(new ReservationNotFoundException(event.orderId()))
                .when(inventoryReservationService).release(event.orderId());

        handler.handle(event);

        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        verifyNoInteractions(inventoryConflictRepository);
        assertEquals(1.0, paymentResultsCounter("DECLINED", "missing").count());
    }

    @Test
    void recordsConflictWhenFailedArrivesAfterConfirmation() {
        PaymentResultEvent event = failedEvent(UUID.randomUUID(), "DECLINED");
        doThrow(new ReservationConflictException(event.orderId(), ReservationStatus.CONFIRMED))
                .when(inventoryReservationService).release(event.orderId());

        handler.handle(event);

        verify(processedPaymentEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertConflictRecorded(event, InventoryConflictReason.FAILED_AFTER_CONFIRMED);
    }

    @Test
    void rejectsInvalidEventsPermanentlyWithoutRecordingThem() {
        List<PaymentResultEvent> invalidEvents = List.of(
                new PaymentResultEvent(
                        EVENT_ID,
                        "PaymentSucceeded",
                        PAYMENT_ID,
                        ORDER_ID,
                        CUSTOMER_ID,
                        "SUCCEEDED",
                        new BigDecimal("-1.00"),
                        "USD",
                        null,
                        null,
                        Instant.now()
                ),
                new PaymentResultEvent(
                        EVENT_ID,
                        "PaymentSucceeded",
                        PAYMENT_ID,
                        ORDER_ID,
                        CUSTOMER_ID,
                        "SUCCEEDED",
                        new BigDecimal("1.00"),
                        "usd",
                        null,
                        null,
                        Instant.now()
                ),
                new PaymentResultEvent(
                        EVENT_ID,
                        "PaymentSucceeded",
                        PAYMENT_ID,
                        ORDER_ID,
                        CUSTOMER_ID,
                        "DECLINED",
                        new BigDecimal("1.00"),
                        "USD",
                        null,
                        null,
                        Instant.now()
                ),
                new PaymentResultEvent(
                        EVENT_ID,
                        "PaymentFailed",
                        PAYMENT_ID,
                        ORDER_ID,
                        CUSTOMER_ID,
                        "SUCCEEDED",
                        new BigDecimal("1.00"),
                        "USD",
                        null,
                        null,
                        Instant.now()
                ),
                new PaymentResultEvent(
                        EVENT_ID,
                        "Unknown",
                        PAYMENT_ID,
                        ORDER_ID,
                        CUSTOMER_ID,
                        "SUCCEEDED",
                        new BigDecimal("1.00"),
                        "USD",
                        null,
                        null,
                        Instant.now()
                )
        );

        for (PaymentResultEvent event : invalidEvents) {
            assertThrows(PermanentInventoryEventException.class, () -> handler.handle(event));
        }
        assertThrows(PermanentInventoryEventException.class, () -> handler.handle(null));

        verifyNoInteractions(
                processedPaymentEventRepository,
                inventoryReservationService,
                inventoryConflictRepository
        );
        assertEquals(1.0, paymentResultsCounter("UNKNOWN", "invalid").count());
        assertEquals(4.0, paymentResultsCounter("SUCCEEDED", "invalid").count());
        assertEquals(1.0, paymentResultsCounter("DECLINED", "invalid").count());
    }

    private void assertConflictRecorded(
            PaymentResultEvent event,
            InventoryConflictReason expectedReason
    ) {
        ArgumentCaptor<InventoryConflictEntity> captor =
                ArgumentCaptor.forClass(InventoryConflictEntity.class);
        verify(inventoryConflictRepository).save(captor.capture());
        InventoryConflictEntity conflict = captor.getValue();
        assertEquals(event.eventId(), ReflectionTestUtils.getField(conflict, "eventId"));
        assertEquals(event.orderId(), ReflectionTestUtils.getField(conflict, "orderId"));
        assertEquals(event.paymentId(), ReflectionTestUtils.getField(conflict, "paymentId"));
        assertEquals(event.status(), ReflectionTestUtils.getField(conflict, "incomingStatus"));
        assertEquals(event.eventType(), ReflectionTestUtils.getField(conflict, "eventType"));
        assertEquals(expectedReason, ReflectionTestUtils.getField(conflict, "reason"));
        String payload = (String) ReflectionTestUtils.getField(conflict, "payload");
        assertTrue(payload.contains(event.eventId().toString()));
        assertEquals(
                1.0,
                meterRegistry.get("products.inventory.conflicts")
                        .tag("reason", expectedReason.name())
                        .counter()
                        .count()
        );
    }

    private Counter paymentResultsCounter(String status, String outcome) {
        return meterRegistry.get("products.inventory.payment.results")
                .tags("status", status, "outcome", outcome)
                .counter();
    }

    private PaymentResultEvent succeededEvent() {
        return new PaymentResultEvent(
                EVENT_ID,
                "PaymentSucceeded",
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                "SUCCEEDED",
                new BigDecimal("42.50"),
                "USD",
                "gateway-ref",
                null,
                Instant.now()
        );
    }

    private PaymentResultEvent timedOutEvent(UUID orderId) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentTimedOut",
                PAYMENT_ID,
                orderId,
                CUSTOMER_ID,
                "TIMED_OUT",
                new BigDecimal("42.50"),
                "USD",
                null,
                "Payment gateway outcome remains unknown",
                Instant.now()
        );
    }

    private PaymentResultEvent failedEvent(UUID orderId, String status) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "PaymentFailed",
                PAYMENT_ID,
                orderId,
                CUSTOMER_ID,
                status,
                new BigDecimal("42.50"),
                "USD",
                null,
                "declined",
                Instant.now()
        );
    }
}
