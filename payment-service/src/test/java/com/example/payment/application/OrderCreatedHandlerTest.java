package com.example.payment.application;

import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.inbox.InboxRepository;
import com.example.payment.messaging.contract.OrderEvent;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import com.example.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OrderCreatedHandlerTest {

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ORDER_ID = UUID.randomUUID();
    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final UUID METHOD_ID = UUID.randomUUID();
    private static final UUID MANDATE_ID = UUID.randomUUID();
    private static final String PROVIDER_TOKEN = "pm_token_1";
    private static final String PROVIDER_MANDATE_ID = "provider_mandate_1";
    private static final String NETWORK_TRANSACTION_ID = "nti_1";
    private static final Duration CHARGE_WINDOW = Duration.ofMinutes(15);
    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final InboxRepository inboxRepository = mock(InboxRepository.class);
    private final PaymentRepository paymentRepository = mock(PaymentRepository.class);
    private final PaymentMethodRepository paymentMethodRepository = mock(PaymentMethodRepository.class);
    private final PaymentMandateRepository paymentMandateRepository = mock(PaymentMandateRepository.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final OrderCreatedHandler handler = new OrderCreatedHandler(
            inboxRepository,
            paymentRepository,
            paymentMethodRepository,
            paymentMandateRepository,
            meterRegistry,
            CHARGE_WINDOW
    );

    @BeforeEach
    void defaultStubs() {
        when(inboxRepository.tryInsert(any())).thenReturn(true);
    }

    @Test
    void rejectsNonPositiveChargeWindow() {
        assertThrows(IllegalArgumentException.class, () -> new OrderCreatedHandler(
                inboxRepository, paymentRepository, paymentMethodRepository,
                paymentMandateRepository, meterRegistry, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new OrderCreatedHandler(
                inboxRepository, paymentRepository, paymentMethodRepository,
                paymentMandateRepository, meterRegistry, Duration.ofSeconds(-1)));
    }

    @Test
    void createsPendingPaymentForActiveMethodAndValidMandate() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE)));
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(mandate()));

        handler.handle(event(METHOD_ID), "raw");

        verify(paymentRepository).createPending(
                any(),
                eq(ORDER_ID),
                eq(EVENT_ID),
                eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")),
                eq("USD"),
                eq("payment:" + EVENT_ID),
                eq(METHOD_ID),
                eq(PROVIDER_TOKEN),
                eq(MANDATE_ID),
                eq(NETWORK_TRANSACTION_ID),
                eq("UNSCHEDULED"),
                isNull(),
                eq(CHARGE_WINDOW)
        );
        assertEquals(1.0, meterRegistry.find("payments.created")
                .tag("currency", "USD").counter().count());
    }

    @Test
    void recordsFailureForMissingPaymentMethodIdWithoutLookups() {
        handler.handle(event(null), "raw");

        verify(paymentMethodRepository, never()).findByIdAndCustomerId(any(), any());
        verify(paymentRepository).createPending(
                any(),
                eq(ORDER_ID),
                eq(EVENT_ID),
                eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")),
                eq("USD"),
                eq("payment:" + EVENT_ID),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                isNull(),
                eq("paymentMethodId is missing"),
                eq(CHARGE_WINDOW)
        );
        assertEquals(1.0, meterRegistry.find("payments.created_without_payment_method")
                .counter().count());
    }

    @Test
    void recordsFailureWhenPaymentMethodIsUnknownOrNotActive() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.empty());

        handler.handle(event(METHOD_ID), "raw");

        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment method not found for customer"),
                eq(CHARGE_WINDOW)
        );

        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.PENDING)));
        handler.handle(event(METHOD_ID), "raw");

        verify(paymentMandateRepository, never()).findActiveByPaymentMethodId(any());
        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment method is not active"),
                eq(CHARGE_WINDOW)
        );
    }

    @Test
    void recordsFailedPaymentForRevokedMethod() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.REVOKED)));

        handler.handle(event(METHOD_ID), "raw");

        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment method is not active"),
                eq(CHARGE_WINDOW)
        );
    }

    @Test
    void recordsFailureWhenActiveCardIsExpired() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(methodWithExpiry(PaymentMethodStatus.ACTIVE, 1, 2000)));

        handler.handle(event(METHOD_ID), "raw");

        verify(paymentMandateRepository, never()).findActiveByPaymentMethodId(any());
        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment card is expired"),
                eq(CHARGE_WINDOW)
        );
    }

    @Test
    void recordsFailureWhenMandateIsMissingOrRejectedByRules() {
        when(paymentMethodRepository.findByIdAndCustomerId(METHOD_ID, CUSTOMER_ID))
                .thenReturn(Optional.of(method(PaymentMethodStatus.ACTIVE)));
        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.empty());

        handler.handle(event(METHOD_ID), "raw");

        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment mandate is not active"),
                eq(CHARGE_WINDOW)
        );

        when(paymentMandateRepository.findActiveByPaymentMethodId(METHOD_ID))
                .thenReturn(Optional.of(mandateWithLimit(100L, "EUR")));
        handler.handle(event(METHOD_ID), "raw");

        verify(paymentRepository).createPending(
                any(), eq(ORDER_ID), eq(EVENT_ID), eq(CUSTOMER_ID),
                eq(new BigDecimal("42.50")), eq("USD"), eq("payment:" + EVENT_ID),
                isNull(), isNull(), isNull(), isNull(), isNull(),
                eq("Payment currency does not match the mandate"),
                eq(CHARGE_WINDOW)
        );
    }

    @Test
    void deduplicatesEventAlreadyPresentInInbox() {
        when(inboxRepository.tryInsert(any())).thenReturn(false);

        handler.handle(event(METHOD_ID), "raw");

        verifyNoInteractions(paymentRepository);
        verify(paymentMethodRepository, never()).findByIdAndCustomerId(any(), any());
        assertEquals(1.0, meterRegistry.find("payments.inbox.duplicates").counter().count());
    }

    @Test
    void rejectsInvalidPayloadBeforeWritingInbox() {
        OrderEvent.Payload invalidStatus = new OrderEvent.Payload(
                ORDER_ID, CUSTOMER_ID, METHOD_ID, "CONFIRMED", "USD",
                new BigDecimal("42.50"), NOW, List.of(item()));
        OrderEvent.Payload invalidCurrency = new OrderEvent.Payload(
                ORDER_ID, CUSTOMER_ID, METHOD_ID, "PENDING", "usd",
                new BigDecimal("42.50"), NOW, List.of(item()));
        OrderEvent.Payload zeroAmount = new OrderEvent.Payload(
                ORDER_ID, CUSTOMER_ID, METHOD_ID, "PENDING", "USD",
                BigDecimal.ZERO, NOW, List.of(item()));
        OrderEvent.Payload missingItems = new OrderEvent.Payload(
                ORDER_ID, CUSTOMER_ID, METHOD_ID, "PENDING", "USD",
                new BigDecimal("42.50"), NOW, null);

        for (OrderEvent.Payload payload : List.of(
                invalidStatus, invalidCurrency, zeroAmount, missingItems)) {
            OrderEvent event = new OrderEvent(
                    EVENT_ID, "OrderCreated", "Order", ORDER_ID, NOW, payload);
            assertThrows(IllegalArgumentException.class, () -> handler.handle(event, "raw"));
        }
        verify(inboxRepository, never()).tryInsert(any());
    }

    private OrderEvent event(UUID paymentMethodId) {
        return new OrderEvent(
                EVENT_ID,
                "OrderCreated",
                "Order",
                ORDER_ID,
                NOW,
                new OrderEvent.Payload(
                        ORDER_ID,
                        CUSTOMER_ID,
                        paymentMethodId,
                        "PENDING",
                        "USD",
                        new BigDecimal("42.50"),
                        NOW,
                        List.of(item())
                )
        );
    }

    private OrderEvent.Item item() {
        return new OrderEvent.Item(
                1,
                UUID.randomUUID(),
                "Coffee",
                2,
                new BigDecimal("21.25")
        );
    }

    private SavedPaymentMethod method(PaymentMethodStatus status) {
        return methodWithExpiry(status, 12, 2030);
    }

    private SavedPaymentMethod methodWithExpiry(
            PaymentMethodStatus status,
            int expMonth,
            int expYear
    ) {
        return new SavedPaymentMethod(
                METHOD_ID,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                PROVIDER_TOKEN,
                "PSP_TOKEN",
                "visa",
                "4242",
                expMonth,
                expYear,
                null,
                null,
                "fp_1",
                status,
                null,
                "setup:" + METHOD_ID,
                true,
                NOW,
                null,
                null
        );
    }

    private PaymentMandate mandate() {
        return mandateWithLimit(null, null);
    }

    private PaymentMandate mandateWithLimit(Long maxAmountMinor, String currency) {
        return new PaymentMandate(
                MANDATE_ID,
                METHOD_ID,
                PROVIDER_MANDATE_ID,
                MandateType.UNSCHEDULED,
                MandateStatus.ACTIVE,
                NOW,
                "127.0.0.1",
                "agent",
                "2026-12",
                NETWORK_TRANSACTION_ID,
                "NOT_REQUIRED",
                maxAmountMinor,
                currency,
                null,
                null,
                null,
                null,
                NOW
        );
    }
}
