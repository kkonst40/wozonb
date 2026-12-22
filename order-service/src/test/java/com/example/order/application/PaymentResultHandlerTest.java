package com.example.order.application;

import com.example.order.domain.OrderEntity;
import com.example.order.domain.OrderStatus;
import com.example.order.inbox.PaymentConflictEntity;
import com.example.order.inbox.PaymentConflictRepository;
import com.example.order.inbox.ProcessedPaymentEventEntity;
import com.example.order.inbox.ProcessedPaymentEventRepository;
import com.example.order.messaging.contract.PaymentResultEvent;
import com.example.order.repository.OrderRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentResultHandlerTest {

    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID PAYMENT_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final BigDecimal ORDER_TOTAL = new BigDecimal("21.25");

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final ProcessedPaymentEventRepository processedEventRepository =
            mock(ProcessedPaymentEventRepository.class);
    private final PaymentConflictRepository paymentConflictRepository = mock(PaymentConflictRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentResultHandler handler = new PaymentResultHandler(
            orderRepository,
            processedEventRepository,
            paymentConflictRepository,
            JsonMapper.builder().build(),
            meterRegistry
    );

    @BeforeEach
    void defaultStubs() {
        when(processedEventRepository.existsById(any())).thenReturn(false);
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(OrderStatus.PENDING)));
        when(orderRepository.transitionIfPending(any(), any(), any(), any())).thenReturn(1);
    }

    @Test
    void rejectsNullEvent() {
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(null));
        assertMetric("UNKNOWN", "invalid");
    }

    @Test
    void rejectsNullRequiredFields() {
        PaymentResultEvent valid = succeededEvent();

        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                null, valid.eventType(), valid.paymentId(), valid.orderId(), valid.customerId(),
                valid.status(), valid.amount(), valid.currency(), valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), null, valid.paymentId(), valid.orderId(), valid.customerId(),
                valid.status(), valid.amount(), valid.currency(), valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), valid.eventType(), null, valid.orderId(), valid.customerId(),
                valid.status(), valid.amount(), valid.currency(), valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), valid.eventType(), valid.paymentId(), null, valid.customerId(),
                valid.status(), valid.amount(), valid.currency(), valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), valid.eventType(), valid.paymentId(), valid.orderId(), valid.customerId(),
                valid.status(), null, valid.currency(), valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), valid.eventType(), valid.paymentId(), valid.orderId(), valid.customerId(),
                valid.status(), valid.amount(), null, valid.gatewayReference(),
                valid.failureReason(), valid.occurredAt())));
        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(new PaymentResultEvent(
                valid.eventId(), valid.eventType(), valid.paymentId(), valid.orderId(), valid.customerId(),
                valid.status(), valid.amount(), valid.currency(), valid.gatewayReference(),
                valid.failureReason(), null)));
    }

    @Test
    void rejectsNegativeAmount() {
        assertThrows(
                PermanentPaymentResultException.class,
                () -> handler.handle(event("PaymentSucceeded", "SUCCEEDED", "-1.00", "USD"))
        );
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    void zeroAmountPassesValidationButDoesNotMatchOrderTotal() {
        assertThrows(
                PermanentPaymentResultException.class,
                () -> handler.handle(event("PaymentSucceeded", "SUCCEEDED", "0.00", "USD"))
        );
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    void rejectsCurrencyThatIsNotThreeUppercaseLetters() {
        for (String currency : List.of("usd", "US", "USDX", "")) {
            assertThrows(
                    PermanentPaymentResultException.class,
                    () -> handler.handle(event("PaymentSucceeded", "SUCCEEDED", "21.25", currency)),
                    "Currency should be rejected: " + currency
            );
        }
    }

    @Test
    void rejectsEventTypeAndStatusMismatch() {
        String[][] invalidPairs = {
                {"PaymentSucceeded", "DECLINED"},
                {"PaymentSucceeded", "FAILED"},
                {"PaymentFailed", "SUCCEEDED"},
                {"PaymentFailed", "PENDING"},
                {"PaymentTimedOut", "FAILED"},
                {"PaymentTimedOut", "DECLINED"},
                {"UnknownType", "SUCCEEDED"}
        };

        for (String[] pair : invalidPairs) {
            assertThrows(
                    PermanentPaymentResultException.class,
                    () -> handler.handle(event(pair[0], pair[1], "21.25", "USD")),
                    "Pair should be rejected: " + pair[0] + "/" + pair[1]
            );
        }
    }

    @Test
    void ignoresDuplicateEventBeforeLookingUpOrder() {
        PaymentResultEvent event = succeededEvent();
        when(processedEventRepository.existsById(event.eventId())).thenReturn(true);

        handler.handle(event);

        verify(orderRepository, never()).findById(any());
        verify(processedEventRepository, never()).save(any());
        assertMetric("SUCCEEDED", "duplicate");
    }

    @Test
    void rejectsUnknownOrderWithoutMarkingEventProcessed() {
        PaymentResultEvent event = succeededEvent();
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.empty());

        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(event));

        verify(processedEventRepository, never()).save(any());
        verify(paymentConflictRepository, never()).save(any());
        assertMetric("SUCCEEDED", "unknown_order");
    }

    @Test
    void rejectsAmountMismatchWithoutChangingOrder() {
        assertThrows(
                PermanentPaymentResultException.class,
                () -> handler.handle(event("PaymentSucceeded", "SUCCEEDED", "10.00", "USD"))
        );

        verify(processedEventRepository, never()).save(any());
        verify(orderRepository, never()).transitionIfPending(any(), any(), any(), any());
        assertMetric("SUCCEEDED", "mismatch");
    }

    @Test
    void comparesAmountsIgnoringScale() {
        handler.handle(event("PaymentSucceeded", "SUCCEEDED", "21.2500", "USD"));

        verify(orderRepository).transitionIfPending(
                eq(ORDER_ID),
                eq(OrderStatus.PENDING),
                eq(OrderStatus.CONFIRMED),
                any(Instant.class)
        );
        verify(processedEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertMetric("SUCCEEDED", "confirmed");
    }

    @Test
    void rejectsCurrencyMismatchWithoutChangingOrder() {
        assertThrows(
                PermanentPaymentResultException.class,
                () -> handler.handle(event("PaymentSucceeded", "SUCCEEDED", "21.25", "EUR"))
        );

        verify(processedEventRepository, never()).save(any());
        verify(orderRepository, never()).transitionIfPending(any(), any(), any(), any());
        assertMetric("SUCCEEDED", "mismatch");
    }

    @Test
    void rejectsCustomerMismatchWithoutChangingOrder() {
        PaymentResultEvent valid = succeededEvent();
        PaymentResultEvent mismatch = new PaymentResultEvent(
                valid.eventId(),
                valid.eventType(),
                valid.paymentId(),
                valid.orderId(),
                UUID.randomUUID(),
                valid.status(),
                valid.amount(),
                valid.currency(),
                valid.gatewayReference(),
                valid.failureReason(),
                valid.occurredAt()
        );

        assertThrows(PermanentPaymentResultException.class, () -> handler.handle(mismatch));

        verify(orderRepository, never()).transitionIfPending(any(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
        assertMetric("SUCCEEDED", "mismatch");
    }

    @Test
    void acceptsMissingOptionalCustomerId() {
        PaymentResultEvent valid = succeededEvent();
        PaymentResultEvent withoutCustomer = new PaymentResultEvent(
                valid.eventId(),
                valid.eventType(),
                valid.paymentId(),
                valid.orderId(),
                null,
                valid.status(),
                valid.amount(),
                valid.currency(),
                valid.gatewayReference(),
                valid.failureReason(),
                valid.occurredAt()
        );

        handler.handle(withoutCustomer);

        verify(orderRepository).transitionIfPending(
                eq(ORDER_ID),
                eq(OrderStatus.PENDING),
                eq(OrderStatus.CONFIRMED),
                any(Instant.class)
        );
        assertMetric("SUCCEEDED", "confirmed");
    }

    @Test
    void confirmsPendingOrderOnSucceededPayment() {
        handler.handle(succeededEvent());

        verify(processedEventRepository).save(any());
        assertMetric("SUCCEEDED", "confirmed");
    }

    @Test
    void cancelsPendingOrderOnDeclinedPayment() {
        handler.handle(event("PaymentFailed", "DECLINED", "21.25", "USD"));

        verify(orderRepository).transitionIfPending(
                eq(ORDER_ID),
                eq(OrderStatus.PENDING),
                eq(OrderStatus.CANCELLED),
                any(Instant.class)
        );
        assertMetric("DECLINED", "cancelled");
    }

    @Test
    void cancelsPendingOrderOnPaymentTimeoutWithReason() {
        when(orderRepository.transitionIfPendingWithReason(
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(1);

        handler.handle(event("PaymentTimedOut", "TIMED_OUT", "21.25", "USD"));

        verify(orderRepository).transitionIfPendingWithReason(
                eq(ORDER_ID),
                eq(OrderStatus.PENDING),
                eq(OrderStatus.CANCELLED),
                eq("PAYMENT_TIMEOUT"),
                any(Instant.class)
        );
        verify(processedEventRepository).save(any(ProcessedPaymentEventEntity.class));
        assertMetric("TIMED_OUT", "timed_out");
    }

    @Test
    void ignoresPaymentTimeoutWhenOrderAlreadyTerminal() {
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));

        handler.handle(event("PaymentTimedOut", "TIMED_OUT", "21.25", "USD"));

        verify(orderRepository, never()).transitionIfPendingWithReason(any(), any(), any(), any(), any());
        verify(paymentConflictRepository, never()).save(any());
        verify(processedEventRepository).save(any());
        assertMetric("TIMED_OUT", "already_terminal");
    }

    @Test
    void doesNotCreateConflictWhenOrderAlreadyHasTargetStatus() {
        when(orderRepository.findById(ORDER_ID)).thenReturn(Optional.of(order(OrderStatus.CONFIRMED)));

        handler.handle(succeededEvent());

        verify(orderRepository, never()).transitionIfPending(any(), any(), any(), any());
        verify(paymentConflictRepository, never()).save(any());
        verify(processedEventRepository).save(any());
        assertMetric("SUCCEEDED", "already_terminal");
    }

    @Test
    void treatsLostTransitionToSameTargetAsAlreadyTerminal() {
        when(orderRepository.transitionIfPending(any(), any(), any(), any())).thenReturn(0);
        when(orderRepository.findStatusById(ORDER_ID)).thenReturn(Optional.of(OrderStatus.CONFIRMED));

        handler.handle(succeededEvent());

        verify(paymentConflictRepository, never()).save(any());
        verify(processedEventRepository).save(any());
        assertMetric("SUCCEEDED", "already_terminal");
    }

    @Test
    void throwsWhenTransitionLeavesOrderPending() {
        when(orderRepository.transitionIfPending(any(), any(), any(), any())).thenReturn(0);
        when(orderRepository.findStatusById(ORDER_ID)).thenReturn(Optional.of(OrderStatus.PENDING));

        assertThrows(IllegalStateException.class, () -> handler.handle(succeededEvent()));

        verify(processedEventRepository, never()).save(any());
    }

    @Test
    void recordsConflictWhenSucceededArrivesAfterCancellation() {
        when(orderRepository.transitionIfPending(any(), any(), any(), any())).thenReturn(0);
        when(orderRepository.findStatusById(ORDER_ID)).thenReturn(Optional.of(OrderStatus.CANCELLED));

        handler.handle(succeededEvent());

        PaymentConflictEntity conflict = captureConflict();
        assertEquals(PaymentConflictReason.SUCCEEDED_AFTER_CANCELLED,
                ReflectionTestUtils.getField(conflict, "reason"));
        verify(processedEventRepository).save(any());
        assertMetric("SUCCEEDED", "conflict");
    }

    @Test
    void recordsConflictWhenFailureArrivesAfterConfirmation() {
        when(orderRepository.transitionIfPending(any(), any(), any(), any())).thenReturn(0);
        when(orderRepository.findStatusById(ORDER_ID)).thenReturn(Optional.of(OrderStatus.CONFIRMED));

        handler.handle(event("PaymentFailed", "FAILED", "21.25", "USD"));

        PaymentConflictEntity conflict = captureConflict();
        assertEquals(PaymentConflictReason.FAILED_AFTER_CONFIRMED,
                ReflectionTestUtils.getField(conflict, "reason"));
        verify(processedEventRepository).save(any());
        assertMetric("FAILED", "conflict");
    }

    @Test
    void labelsUnknownStatusesAsUnknownInMetrics() {
        assertThrows(
                PermanentPaymentResultException.class,
                () -> handler.handle(event("PaymentSucceeded", "PENDING", "21.25", "USD"))
        );

        assertMetric("UNKNOWN", "invalid");
    }

    private PaymentResultEvent succeededEvent() {
        return event("PaymentSucceeded", "SUCCEEDED", "21.25", "USD");
    }

    private PaymentResultEvent event(String eventType, String status, String amount, String currency) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                PAYMENT_ID,
                ORDER_ID,
                CUSTOMER_ID,
                status,
                new BigDecimal(amount),
                currency,
                "gw_ref",
                "DECLINED".equals(status) ? "declined" : null,
                Instant.now()
        );
    }

    private OrderEntity order(OrderStatus status) {
        return new OrderEntity(
                ORDER_ID,
                CUSTOMER_ID,
                UUID.randomUUID(),
                status,
                "USD",
                ORDER_TOTAL,
                Instant.now(),
                "key",
                "hash",
                OrderRequestHasher.VERSION
        );
    }

    private PaymentConflictEntity captureConflict() {
        ArgumentCaptor<PaymentConflictEntity> captor = ArgumentCaptor.forClass(PaymentConflictEntity.class);
        verify(paymentConflictRepository).save(captor.capture());
        return captor.getValue();
    }

    private void assertMetric(String status, String outcome) {
        var counter = meterRegistry.find("orders.payment.results")
                .tag("status", status)
                .tag("outcome", outcome)
                .counter();
        assertNotNull(counter, "Expected metric " + status + "/" + outcome);
        assertEquals(1.0, counter.count());
    }
}
