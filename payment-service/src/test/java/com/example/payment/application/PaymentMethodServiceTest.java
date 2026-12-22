package com.example.payment.application;

import com.example.payment.api.dto.CreatePaymentMethodRequest;
import com.example.payment.api.dto.PaymentMethodResponse;
import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.gateway.CardDetails;
import com.example.payment.gateway.GatewayPaymentMethodStatus;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.gateway.PaymentMethodDetails;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentMethodServiceTest {

    private static final UUID CUSTOMER_ID = UUID.randomUUID();
    private static final String PROVIDER_ID = "pm_provider_1";
    private static final String TERMS = "2026-12";

    private final PaymentGateway paymentGateway = mock(PaymentGateway.class);
    private final PaymentMethodRepository paymentMethodRepository = mock(PaymentMethodRepository.class);
    private final PaymentMandateRepository paymentMandateRepository = mock(PaymentMandateRepository.class);
    private final PaymentMethodStore paymentMethodStore = mock(PaymentMethodStore.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
    private final PaymentMethodService service = new PaymentMethodService(
            paymentGateway,
            paymentMethodRepository,
            paymentMandateRepository,
            paymentMethodStore,
            meterRegistry
    );

    @BeforeEach
    void defaultStubs() {
        when(paymentMethodRepository.findByIdempotencyKey(anyString())).thenReturn(Optional.empty());
        when(paymentMethodRepository.findByProviderPaymentMethodId(anyString())).thenReturn(Optional.empty());
        when(paymentMethodRepository.findByCustomerId(any())).thenReturn(List.of());
        when(paymentMandateRepository.findByPaymentMethodId(any())).thenReturn(Optional.empty());
    }

    @Test
    void rejectsMissingIdempotencyKey() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bind(request(), null, "127.0.0.1", "agent"));
        assertThrows(IllegalArgumentException.class,
                () -> service.bind(request(), "  ", "127.0.0.1", "agent"));
        verify(paymentGateway, never()).fetchPaymentMethod(any());
    }

    @Test
    void rejectsUnsupportedOrMissingMandateType() {
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("RECURRING", TERMS, null, null, null), "setup:1", "ip", "agent"));
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request(null, TERMS, null, null, null), "setup:1", "ip", "agent"));
        verify(paymentGateway, never()).fetchPaymentMethod(any());
    }

    @Test
    void acceptsLowerCaseMandateType() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());

        PaymentMethodResponse response = service.bind(
                request("unscheduled", TERMS, null, null, null), "setup:1", "ip", "agent");

        assertEquals("ACTIVE", response.status());
    }

    @Test
    void rejectsInvalidMandateRequest() {
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("UNSCHEDULED", TERMS, 0L, "USD", null), "setup:1", "ip", "agent"));
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("UNSCHEDULED", TERMS, -5L, "USD", null), "setup:1", "ip", "agent"));
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("UNSCHEDULED", TERMS, 100L, "US", null), "setup:1", "ip", "agent"));
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("UNSCHEDULED", TERMS, 100L, null, null), "setup:1", "ip", "agent"));
        assertThrows(IllegalArgumentException.class, () -> service.bind(
                request("UNSCHEDULED", TERMS, null, null, "WEEKLY"), "setup:1", "ip", "agent"));
    }

    @Test
    void replaysExistingMethodForMatchingIdempotentRequest() {
        SavedPaymentMethod existing = method(UUID.randomUUID(), CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdempotencyKey("setup:1")).thenReturn(Optional.of(existing));
        when(paymentMandateRepository.findByPaymentMethodId(existing.id()))
                .thenReturn(Optional.of(mandate(existing.id(), MandateType.UNSCHEDULED, TERMS)));

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertEquals(existing.id(), response.id());
        assertEquals("ACTIVE", response.status());
        verify(paymentGateway, never()).fetchPaymentMethod(any());
        verify(paymentMethodStore, never()).createActive(any(), any());
    }

    @Test
    void rejectsIdempotencyKeyReuseWithDifferentRequest() {
        SavedPaymentMethod existing = method(UUID.randomUUID(), UUID.randomUUID(), "other_pm",
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdempotencyKey("setup:1")).thenReturn(Optional.of(existing));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
    }

    @Test
    void rejectsReplayWhenMandateTermsChanged() {
        SavedPaymentMethod existing = method(UUID.randomUUID(), CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdempotencyKey("setup:1")).thenReturn(Optional.of(existing));
        when(paymentMandateRepository.findByPaymentMethodId(existing.id()))
                .thenReturn(Optional.of(mandate(existing.id(), MandateType.UNSCHEDULED, "2027-01")));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
    }

    @Test
    void rejectsReplayWhenExistingMethodHasNoMandate() {
        SavedPaymentMethod existing = method(UUID.randomUUID(), CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdempotencyKey("setup:1")).thenReturn(Optional.of(existing));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
    }

    @Test
    void rejectsTokenAlreadyBoundToAnotherCustomer() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        SavedPaymentMethod other = method(UUID.randomUUID(), UUID.randomUUID(), PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByProviderPaymentMethodId(PROVIDER_ID)).thenReturn(Optional.of(other));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
        verify(paymentMethodStore, never()).createActive(any(), any());
    }

    @Test
    void replaysTokenForSameCustomerWithMatchingMandate() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        SavedPaymentMethod existing = method(UUID.randomUUID(), CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByProviderPaymentMethodId(PROVIDER_ID)).thenReturn(Optional.of(existing));
        when(paymentMandateRepository.findByPaymentMethodId(existing.id()))
                .thenReturn(Optional.of(mandate(existing.id(), MandateType.UNSCHEDULED, TERMS)));

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertEquals(existing.id(), response.id());
        verify(paymentMethodStore, never()).createActive(any(), any());
    }

    @Test
    void rejectsInvalidGatewayDetails() {
        List<PaymentMethodDetails> invalid = List.of(
                detailsWithCard(null),
                new PaymentMethodDetails("", CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails("other", CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        null, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, null, "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, new CardDetails(null, "4242", 12, 2030, null, "fp"),
                        "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, new CardDetails("visa", null, 12, 2030, null, "fp"),
                        "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, new CardDetails("visa", "4242", 0, 2030, null, "fp"),
                        "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, new CardDetails("visa", "4242", 13, 2030, null, "fp"),
                        "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, new CardDetails("visa", "4242", 12, 1999, null, "fp"),
                        "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, UUID.randomUUID().toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "RECURRING", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", "2027-01"),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), null, "nti",
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", null,
                        GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS),
                new PaymentMethodDetails(PROVIDER_ID, CUSTOMER_ID.toString(), "m", "nti",
                        GatewayPaymentMethodStatus.REQUIRES_ACTION, " ", card(), "UNSCHEDULED", TERMS)
        );

        for (PaymentMethodDetails details : invalid) {
            when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(details);
            assertThrows(
                    PaymentMethodBindingException.class,
                    () -> service.bind(request(), "setup:1", "ip", "agent"),
                    "Expected invalid details to be rejected: " + details
            );
        }
    }

    @Test
    void rejectsExpiredCardDetailsOnBind() {
        PaymentMethodDetails expired = new PaymentMethodDetails(
                PROVIDER_ID,
                CUSTOMER_ID.toString(),
                "provider_mandate_1",
                "nti_1",
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                new CardDetails("visa", "4242", 1, 2000, null, "fp_1"),
                "UNSCHEDULED",
                TERMS
        );
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(expired);

        assertThrows(PaymentMethodBindingException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
        verify(paymentMethodStore, never()).createActive(any(), any());
        verify(paymentMethodStore, never()).createPending(any(), any());
    }

    @Test
    void confirmRejectsExpiredPendingCardWithoutCallingGateway() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = new SavedPaymentMethod(
                methodId,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                PROVIDER_ID,
                "PSP_TOKEN",
                "visa",
                "4242",
                1,
                2000,
                null,
                null,
                "fp_1",
                PaymentMethodStatus.PENDING,
                "ch_1",
                "setup:key",
                false,
                Instant.now(),
                null,
                null
        );
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "ch_1"));
        verify(paymentMethodStore).markFailed(methodId);
        verify(paymentGateway, never()).confirmPaymentMethod(any(), any());
    }

    @Test
    void bindsActiveMethodAndMakesItDefault() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertEquals("ACTIVE", response.status());
        assertTrue(response.isDefault());
        assertNull(response.revokedAt());
        assertNull(response.nextAction());
        assertEquals("visa", response.brand());
        assertEquals("4242", response.last4());
        ArgumentCaptor<SavedPaymentMethod> methodCaptor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        ArgumentCaptor<PaymentMandate> mandateCaptor = ArgumentCaptor.forClass(PaymentMandate.class);
        verify(paymentMethodStore).createActive(methodCaptor.capture(), mandateCaptor.capture());
        assertTrue(methodCaptor.getValue().defaultMethod());
        assertEquals(PaymentMethodStatus.ACTIVE, methodCaptor.getValue().status());
        assertEquals(MandateStatus.ACTIVE, mandateCaptor.getValue().status());
        assertEquals("ip", mandateCaptor.getValue().consentIp());
    }

    @Test
    void bindsPendingMethodAndReturnsNextAction() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(pendingDetails());

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertEquals("PENDING_3DS", response.status());
        assertFalse(response.isDefault());
        assertNull(response.revokedAt());
        assertNotNull(response.nextAction());
        assertEquals("CONFIRM_3DS", response.nextAction().type());
        assertEquals("ch_1", response.nextAction().challengeId());
        ArgumentCaptor<SavedPaymentMethod> methodCaptor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodStore).createPending(methodCaptor.capture(), any());
        assertFalse(methodCaptor.getValue().defaultMethod());
        assertEquals(PaymentMethodStatus.PENDING, methodCaptor.getValue().status());
        verify(paymentMethodStore, never()).createActive(any(), any());
    }

    @Test
    void bindReturnsPersistedDefaultStateAfterStoreResolvesConcurrentDefault() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        when(paymentMethodRepository.findByIdAndCustomerId(any(), any()))
                .thenAnswer(invocation -> Optional.of(method(
                        invocation.getArgument(0),
                        CUSTOMER_ID,
                        PROVIDER_ID,
                        PaymentMethodStatus.ACTIVE,
                        false
                )));

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertFalse(response.isDefault());
        verify(paymentMethodRepository).findByIdAndCustomerId(any(), any());
        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodStore).createActive(captor.capture(), any());
        assertTrue(captor.getValue().defaultMethod());
    }

    @Test
    void bindIncrementsBoundMetricForActiveAndPendingMethods() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());

        service.bind(request(), "setup:active:metric", "ip", "agent");

        assertEquals(1.0, meterRegistry.find("payments.payment_methods.bound")
                .tag("status", "ACTIVE").counter().count());

        UUID pendingCustomer = UUID.randomUUID();
        when(paymentGateway.fetchPaymentMethod("pm_pending_metric")).thenReturn(new PaymentMethodDetails(
                "pm_pending_metric",
                pendingCustomer.toString(),
                null,
                null,
                GatewayPaymentMethodStatus.REQUIRES_ACTION,
                "ch_pending",
                card(),
                "UNSCHEDULED",
                TERMS
        ));
        service.bind(new CreatePaymentMethodRequest(
                pendingCustomer,
                "pm_pending_metric",
                new CreatePaymentMethodRequest.MandateRequest("UNSCHEDULED", TERMS, null, null, null)
        ), "setup:pending:metric", "ip", "agent");

        assertEquals(1.0, meterRegistry.find("payments.payment_methods.bound")
                .tag("status", "PENDING_3DS").counter().count());
    }

    @Test
    void doesNotMakeNewMethodDefaultWhenAnotherDefaultExists() {
        SavedPaymentMethod existingDefault = method(UUID.randomUUID(), CUSTOMER_ID, "other",
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(existingDefault));
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());

        service.bind(request(), "setup:1", "ip", "agent");

        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodStore).createActive(captor.capture(), any());
        assertFalse(captor.getValue().defaultMethod());
    }

    @Test
    void replaysExistingMethodAfterCreationRace() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        SavedPaymentMethod existing = method(UUID.randomUUID(), CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByProviderPaymentMethodId(PROVIDER_ID))
                .thenReturn(Optional.empty(), Optional.of(existing));
        when(paymentMandateRepository.findByPaymentMethodId(existing.id()))
                .thenReturn(Optional.of(mandate(existing.id(), MandateType.UNSCHEDULED, TERMS)));
        doThrow(new DataIntegrityViolationException("duplicate")).doNothing()
                .when(paymentMethodStore).createActive(any(), any());

        PaymentMethodResponse response = service.bind(request(), "setup:1", "ip", "agent");

        assertEquals(existing.id(), response.id());
    }

    @Test
    void retriesWithoutDefaultWhenDefaultUniquenessConflicts() {
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        doThrow(new DataIntegrityViolationException("default conflict")).doNothing()
                .when(paymentMethodStore).createActive(any(), any());

        service.bind(request(), "setup:1", "ip", "agent");

        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodStore, times(2)).createActive(captor.capture(), any());
        assertTrue(captor.getAllValues().get(0).defaultMethod());
        assertFalse(captor.getAllValues().get(1).defaultMethod());
    }

    @Test
    void rethrowsConflictWhenNonDefaultCreationFails() {
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(
                method(UUID.randomUUID(), CUSTOMER_ID, "other", PaymentMethodStatus.ACTIVE, true)));
        when(paymentGateway.fetchPaymentMethod(PROVIDER_ID)).thenReturn(validDetails());
        doThrow(new DataIntegrityViolationException("duplicate"))
                .when(paymentMethodStore).createActive(any(), any());

        assertThrows(DataIntegrityViolationException.class,
                () -> service.bind(request(), "setup:1", "ip", "agent"));
        verify(paymentMethodStore, times(1)).createActive(any(), any());
    }

    @Test
    void confirmActivatesPendingMethod() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.PENDING, false, "ch_1");
        SavedPaymentMethod active = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending), Optional.of(active));
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of());
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(mandate(methodId, MandateType.UNSCHEDULED, TERMS)));
        when(paymentGateway.confirmPaymentMethod(PROVIDER_ID, "ch_1")).thenReturn(validDetails());
        when(paymentMethodStore.activate(methodId, CUSTOMER_ID, validDetails()))
                .thenReturn(mandate(methodId, MandateType.UNSCHEDULED, TERMS));

        PaymentMethodResponse response = service.confirm(methodId, CUSTOMER_ID, "ch_1");

        assertEquals("ACTIVE", response.status());
        verify(paymentMethodStore).activate(methodId, CUSTOMER_ID, validDetails());
    }

    @Test
    void confirmReturnsAlreadyActiveMethodWithoutCallingGateway() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod active = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(active));

        PaymentMethodResponse response = service.confirm(methodId, CUSTOMER_ID, null);

        assertEquals("ACTIVE", response.status());
        assertTrue(response.isDefault());
        assertNull(response.nextAction());
        verify(paymentGateway, never()).confirmPaymentMethod(any(), any());
    }

    @Test
    void confirmRejectsMethodInNonPendingStatus() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod failed = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.FAILED, false);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(failed));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "ch_1"));
    }

    @Test
    void confirmRejectsInvalidChallengeId() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.PENDING, false, "ch_1");
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending));

        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, null));
        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, " "));
        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "wrong"));
        verify(paymentGateway, never()).confirmPaymentMethod(any(), any());
    }

    @Test
    void confirmMarksMethodFailedOnPermanentGatewayError() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.PENDING, false, "ch_1");
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending));
        when(paymentGateway.confirmPaymentMethod(PROVIDER_ID, "ch_1"))
                .thenThrow(new PermanentPaymentGatewayException("rejected"));

        assertThrows(PermanentPaymentGatewayException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "ch_1"));
        verify(paymentMethodStore).markFailed(methodId);
    }

    @Test
    void confirmMarksMethodFailedWhenGatewayDoesNotActivateIt() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.PENDING, false, "ch_1");
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending));
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(mandate(methodId, MandateType.UNSCHEDULED, TERMS)));
        when(paymentGateway.confirmPaymentMethod(PROVIDER_ID, "ch_1")).thenReturn(null);

        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "ch_1"));
        verify(paymentMethodStore).markFailed(methodId);
    }

    @Test
    void confirmRejectsDetailsForDifferentCustomerOrMandate() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod pending = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.PENDING, false, "ch_1");
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(pending));
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(mandate(methodId, MandateType.UNSCHEDULED, TERMS)));
        PaymentMethodDetails wrongCustomer = new PaymentMethodDetails(
                PROVIDER_ID, UUID.randomUUID().toString(), "m", "nti",
                GatewayPaymentMethodStatus.ACTIVE, null, card(), "UNSCHEDULED", TERMS);
        when(paymentGateway.confirmPaymentMethod(PROVIDER_ID, "ch_1")).thenReturn(wrongCustomer);

        assertThrows(PaymentMethodBindingException.class,
                () -> service.confirm(methodId, CUSTOMER_ID, "ch_1"));
        verify(paymentMethodStore).markFailed(methodId);
    }

    @Test
    void getAndListMapRepositoryResults() {
        UUID methodId = UUID.randomUUID();
        SavedPaymentMethod active = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(active));
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(active));

        assertEquals(methodId, service.get(methodId, CUSTOMER_ID).id());
        assertEquals(1, service.list(CUSTOMER_ID).size());
        assertThrows(PaymentMethodNotFoundException.class,
                () -> service.get(UUID.randomUUID(), CUSTOMER_ID));
    }

    @Test
    void mapsRevokedStateDefaultFlagAndTimestamps() {
        UUID methodId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant revokedAt = Instant.parse("2026-12-02T11:00:00Z");
        SavedPaymentMethod revoked = new SavedPaymentMethod(
                methodId,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                PROVIDER_ID,
                "PSP_TOKEN",
                "visa",
                "4242",
                12,
                2030,
                null,
                null,
                "fp_1",
                PaymentMethodStatus.REVOKED,
                null,
                "setup:key",
                false,
                createdAt,
                null,
                revokedAt
        );
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(revoked));
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(revoked));

        PaymentMethodResponse single = service.get(methodId, CUSTOMER_ID);
        PaymentMethodResponse listed = service.list(CUSTOMER_ID).getFirst();

        assertEquals("REVOKED", single.status());
        assertFalse(single.isDefault());
        assertEquals(createdAt, single.createdAt());
        assertEquals(revokedAt, single.revokedAt());
        assertEquals(single, listed);
    }

    @Test
    void setDefaultDelegatesToStoreAndReturnsRefreshedMethod() {
        UUID methodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        SavedPaymentMethod updated = method(methodId, CUSTOMER_ID, PROVIDER_ID,
                PaymentMethodStatus.ACTIVE, true);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(updated));
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(new PaymentMandate(
                        mandateId,
                        methodId,
                        "provider_mandate_1",
                        MandateType.UNSCHEDULED,
                        MandateStatus.ACTIVE,
                        Instant.now(),
                        "127.0.0.1",
                        "agent",
                        TERMS,
                        "nti_1",
                        "NOT_REQUIRED",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        Instant.now()
                )));

        PaymentMethodResponse response = service.setDefault(methodId, CUSTOMER_ID);

        verify(paymentMethodStore).selectDefault(methodId, CUSTOMER_ID);
        assertEquals(methodId, response.id());
        assertEquals("ACTIVE", response.status());
        assertTrue(response.isDefault());
        assertEquals(mandateId, response.mandateId());
    }

    @Test
    void setDefaultPropagatesStoreConflictAndReloadNotFound() {
        UUID methodId = UUID.randomUUID();
        doThrow(new PaymentMethodStateException("inactive"))
                .when(paymentMethodStore).selectDefault(methodId, CUSTOMER_ID);

        assertThrows(PaymentMethodStateException.class,
                () -> service.setDefault(methodId, CUSTOMER_ID));

        doNothing().when(paymentMethodStore).selectDefault(methodId, CUSTOMER_ID);
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.empty());
        assertThrows(PaymentMethodNotFoundException.class,
                () -> service.setDefault(methodId, CUSTOMER_ID));
    }

    @Test
    void revokeDelegatesToStore() {
        UUID methodId = UUID.randomUUID();

        service.revoke(methodId, CUSTOMER_ID);

        verify(paymentMethodStore).revoke(methodId, CUSTOMER_ID);
        verify(paymentMethodRepository, never()).revoke(any(), any());
        verify(paymentGateway, never()).fetchPaymentMethod(any());
    }

    private CreatePaymentMethodRequest request() {
        return request("UNSCHEDULED", TERMS, null, null, null);
    }

    private CreatePaymentMethodRequest request(String type, String terms, Long maxAmountMinor,
                                               String currency, String frequency) {
        return new CreatePaymentMethodRequest(
                CUSTOMER_ID,
                PROVIDER_ID,
                new CreatePaymentMethodRequest.MandateRequest(type, terms, maxAmountMinor, currency, frequency)
        );
    }

    private PaymentMethodDetails validDetails() {
        return new PaymentMethodDetails(
                PROVIDER_ID,
                CUSTOMER_ID.toString(),
                "provider_mandate_1",
                "nti_1",
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                card(),
                "UNSCHEDULED",
                TERMS
        );
    }

    private PaymentMethodDetails pendingDetails() {
        return new PaymentMethodDetails(
                PROVIDER_ID,
                CUSTOMER_ID.toString(),
                null,
                null,
                GatewayPaymentMethodStatus.REQUIRES_ACTION,
                "ch_1",
                card(),
                "UNSCHEDULED",
                TERMS
        );
    }

    private PaymentMethodDetails detailsWithCard(CardDetails card) {
        return new PaymentMethodDetails(
                PROVIDER_ID,
                CUSTOMER_ID.toString(),
                "provider_mandate_1",
                "nti_1",
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                card,
                "UNSCHEDULED",
                TERMS
        );
    }

    private CardDetails card() {
        return new CardDetails("visa", "4242", 12, 2030, null, "fp_1");
    }

    private SavedPaymentMethod method(UUID id, UUID customerId, String providerId,
                                      PaymentMethodStatus status, boolean isDefault) {
        return method(id, customerId, providerId, status, isDefault, null);
    }

    private SavedPaymentMethod method(UUID id, UUID customerId, String providerId,
                                      PaymentMethodStatus status, boolean isDefault, String challengeId) {
        return new SavedPaymentMethod(
                id,
                customerId,
                "MOCK_PSP",
                customerId.toString(),
                providerId,
                "PSP_TOKEN",
                "visa",
                "4242",
                12,
                2030,
                null,
                null,
                "fp_1",
                status,
                challengeId,
                "setup:key",
                isDefault,
                Instant.now(),
                null,
                null
        );
    }

    private PaymentMandate mandate(UUID methodId, MandateType type, String termsVersion) {
        return new PaymentMandate(
                UUID.randomUUID(),
                methodId,
                "provider_mandate_1",
                type,
                MandateStatus.ACTIVE,
                Instant.now(),
                "127.0.0.1",
                "agent",
                termsVersion,
                "nti_1",
                "NOT_REQUIRED",
                null,
                null,
                null,
                null,
                null,
                null,
                Instant.now()
        );
    }
}
