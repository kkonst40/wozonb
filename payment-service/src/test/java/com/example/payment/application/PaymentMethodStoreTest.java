package com.example.payment.application;

import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.gateway.CardDetails;
import com.example.payment.gateway.GatewayPaymentMethodStatus;
import com.example.payment.gateway.PaymentMethodDetails;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentMethodStoreTest {

    private static final UUID CUSTOMER_ID =
            UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String PROVIDER_TOKEN = "pm_provider_1";
    private static final Instant BASE_TIME = Instant.parse("2026-12-01T10:00:00Z");

    private final PaymentMethodRepository paymentMethodRepository = mock(PaymentMethodRepository.class);
    private final PaymentMandateRepository paymentMandateRepository = mock(PaymentMandateRepository.class);
    private final PaymentMethodStore store =
            new PaymentMethodStore(paymentMethodRepository, paymentMandateRepository);

    @Test
    void createActiveLocksCustomerAndClearsDefaultWhenAnotherDefaultExists() {
        SavedPaymentMethod existingDefault = method(
                UUID.randomUUID(), PaymentMethodStatus.ACTIVE, true, BASE_TIME);
        SavedPaymentMethod incoming = method(
                UUID.randomUUID(), PaymentMethodStatus.ACTIVE, true, BASE_TIME.plusSeconds(1));
        PaymentMandate mandate = mandate(incoming.id(), UUID.randomUUID(), MandateStatus.PENDING);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(existingDefault));

        store.createActive(incoming, mandate);

        InOrder order = inOrder(paymentMethodRepository);
        order.verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        order.verify(paymentMethodRepository).findByCustomerId(CUSTOMER_ID);
        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodRepository).insert(captor.capture());
        assertEquals(incoming.id(), captor.getValue().id());
        assertFalse(captor.getValue().defaultMethod());
        verify(paymentMandateRepository).insert(mandate);
    }

    @Test
    void createActivePromotesFirstActiveMethodToDefault() {
        SavedPaymentMethod pendingDefault = method(
                UUID.randomUUID(), PaymentMethodStatus.PENDING, true, BASE_TIME);
        SavedPaymentMethod incoming = method(
                UUID.randomUUID(), PaymentMethodStatus.ACTIVE, false, BASE_TIME.plusSeconds(1));
        PaymentMandate mandate = mandate(incoming.id(), UUID.randomUUID(), MandateStatus.ACTIVE);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(pendingDefault));

        store.createActive(incoming, mandate);

        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodRepository).insert(captor.capture());
        assertTrue(captor.getValue().defaultMethod());
        verify(paymentMandateRepository).insert(mandate);
    }

    @Test
    void createPendingLocksCustomerAndNeverCreatesDefault() {
        SavedPaymentMethod incoming = method(
                UUID.randomUUID(), PaymentMethodStatus.PENDING, true, BASE_TIME);
        PaymentMandate mandate = mandate(incoming.id(), UUID.randomUUID(), MandateStatus.PENDING);

        store.createPending(incoming, mandate);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        ArgumentCaptor<SavedPaymentMethod> captor = ArgumentCaptor.forClass(SavedPaymentMethod.class);
        verify(paymentMethodRepository).insert(captor.capture());
        assertEquals(PaymentMethodStatus.PENDING, captor.getValue().status());
        assertFalse(captor.getValue().defaultMethod());
        verify(paymentMandateRepository).insert(mandate);
    }

    @Test
    void activateMarksMethodAndMandateActiveAndPromotesToDefault() {
        UUID methodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        PaymentMethodDetails details = activeDetails();
        PaymentMandate pendingMandate = mandate(methodId, mandateId, MandateStatus.PENDING);
        PaymentMandate activeMandate = mandate(methodId, mandateId, MandateStatus.ACTIVE);
        when(paymentMethodRepository.activate(methodId)).thenReturn(1);
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(pendingMandate));
        when(paymentMandateRepository.activate(
                mandateId,
                details.providerMandateId(),
                details.networkTransactionId()
        )).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(method(methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.makeDefault(methodId, CUSTOMER_ID)).thenReturn(1);
        when(paymentMandateRepository.findActiveByPaymentMethodId(methodId))
                .thenReturn(Optional.of(activeMandate));

        PaymentMandate result = store.activate(methodId, CUSTOMER_ID, details);

        assertSame(activeMandate, result);
        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMethodRepository).activate(methodId);
        verify(paymentMandateRepository).activate(
                mandateId,
                details.providerMandateId(),
                details.networkTransactionId()
        );
        verify(paymentMethodRepository).makeDefault(methodId, CUSTOMER_ID);
    }

    @Test
    void activateSkipsDefaultPromotionWhenAnotherDefaultExists() {
        UUID methodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        PaymentMethodDetails details = activeDetails();
        PaymentMandate pendingMandate = mandate(methodId, mandateId, MandateStatus.PENDING);
        PaymentMandate activeMandate = mandate(methodId, mandateId, MandateStatus.ACTIVE);
        when(paymentMethodRepository.activate(methodId)).thenReturn(1);
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(pendingMandate));
        when(paymentMandateRepository.activate(
                mandateId,
                details.providerMandateId(),
                details.networkTransactionId()
        )).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(
                method(methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME),
                method(UUID.randomUUID(), PaymentMethodStatus.ACTIVE, true, BASE_TIME)
        ));
        when(paymentMandateRepository.findActiveByPaymentMethodId(methodId))
                .thenReturn(Optional.of(activeMandate));

        assertSame(activeMandate, store.activate(methodId, CUSTOMER_ID, details));

        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void activateRejectsMethodThatIsNoLongerPending() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.activate(methodId)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> store.activate(methodId, CUSTOMER_ID, activeDetails()));

        verify(paymentMandateRepository, never()).findByPaymentMethodId(any());
    }

    @Test
    void activateRejectsMissingOrNoLongerPendingMandate() {
        UUID methodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        PaymentMethodDetails details = activeDetails();
        when(paymentMethodRepository.activate(methodId)).thenReturn(1);
        when(paymentMandateRepository.findByPaymentMethodId(methodId)).thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class,
                () -> store.activate(methodId, CUSTOMER_ID, details));

        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(mandate(methodId, mandateId, MandateStatus.PENDING)));
        when(paymentMandateRepository.activate(
                mandateId,
                details.providerMandateId(),
                details.networkTransactionId()
        )).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> store.activate(methodId, CUSTOMER_ID, details));
    }

    @Test
    void activateRejectsWhenDefaultPromotionFails() {
        UUID methodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        PaymentMethodDetails details = activeDetails();
        when(paymentMethodRepository.activate(methodId)).thenReturn(1);
        when(paymentMandateRepository.findByPaymentMethodId(methodId))
                .thenReturn(Optional.of(mandate(methodId, mandateId, MandateStatus.PENDING)));
        when(paymentMandateRepository.activate(
                mandateId,
                details.providerMandateId(),
                details.networkTransactionId()
        )).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(method(methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.makeDefault(methodId, CUSTOMER_ID)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> store.activate(methodId, CUSTOMER_ID, details));
    }

    @Test
    void selectDefaultRejectsMissingOrNonActiveMethod() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.empty());

        assertThrows(PaymentMethodNotFoundException.class,
                () -> store.selectDefault(methodId, CUSTOMER_ID));

        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.PENDING, false, BASE_TIME)));

        assertThrows(PaymentMethodStateException.class,
                () -> store.selectDefault(methodId, CUSTOMER_ID));

        verify(paymentMethodRepository, never()).makeDefault(any(), any());
        verify(paymentMethodRepository, times(2)).lockCustomer(CUSTOMER_ID);
    }

    @Test
    void selectDefaultIsIdempotentForCurrentDefault() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.ACTIVE, true, BASE_TIME)));

        store.selectDefault(methodId, CUSTOMER_ID);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void selectDefaultMakesActiveMethodDefault() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.makeDefault(methodId, CUSTOMER_ID)).thenReturn(1);

        store.selectDefault(methodId, CUSTOMER_ID);

        verify(paymentMethodRepository).makeDefault(methodId, CUSTOMER_ID);
    }

    @Test
    void selectDefaultRejectsWhenMethodStopsBeingActive() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.makeDefault(methodId, CUSTOMER_ID)).thenReturn(0);

        assertThrows(PaymentMethodStateException.class,
                () -> store.selectDefault(methodId, CUSTOMER_ID));
    }

    @Test
    void revokeRejectsMissingOrTerminalStatus() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.empty());

        assertThrows(PaymentMethodNotFoundException.class,
                () -> store.revoke(methodId, CUSTOMER_ID));

        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.FAILED, false, BASE_TIME)));
        assertThrows(PaymentMethodStateException.class,
                () -> store.revoke(methodId, CUSTOMER_ID));

        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.EXPIRED, false, BASE_TIME)));
        assertThrows(PaymentMethodStateException.class,
                () -> store.revoke(methodId, CUSTOMER_ID));

        verify(paymentMethodRepository, never()).revoke(any(), any());
        verify(paymentMandateRepository, never()).revokeByPaymentMethodId(any());
    }

    @Test
    void revokeIsIdempotentForAlreadyRevokedMethod() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.REVOKED, false, BASE_TIME)));

        store.revoke(methodId, CUSTOMER_ID);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMethodRepository, never()).revoke(any(), any());
        verify(paymentMandateRepository, never()).revokeByPaymentMethodId(any());
        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void revokeActiveNonDefaultMethodRevokesMandateWithoutPromotingDefault() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.revoke(methodId, CUSTOMER_ID)).thenReturn(1);

        store.revoke(methodId, CUSTOMER_ID);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMethodRepository).revoke(methodId, CUSTOMER_ID);
        verify(paymentMandateRepository).revokeByPaymentMethodId(methodId);
        verify(paymentMethodRepository, never()).findByCustomerId(CUSTOMER_ID);
        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void revokePendingMethodRevokesPendingMandate() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.PENDING, false, BASE_TIME)));
        when(paymentMethodRepository.revoke(methodId, CUSTOMER_ID)).thenReturn(1);

        store.revoke(methodId, CUSTOMER_ID);

        verify(paymentMethodRepository).revoke(methodId, CUSTOMER_ID);
        verify(paymentMandateRepository).revokeByPaymentMethodId(methodId);
        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void revokeRejectsWhenConditionalUpdateAffectsNoRow() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findByIdAndCustomerId(methodId, CUSTOMER_ID))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.ACTIVE, false, BASE_TIME)));
        when(paymentMethodRepository.revoke(methodId, CUSTOMER_ID)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> store.revoke(methodId, CUSTOMER_ID));

        verify(paymentMandateRepository, never()).revokeByPaymentMethodId(any());
    }

    @Test
    void revokeDefaultPromotesEarliestActiveCandidateByCreatedAtThenId() {
        UUID defaultId = UUID.randomUUID();
        UUID promotedId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID tiedLaterId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        SavedPaymentMethod defaultMethod = method(
                defaultId, PaymentMethodStatus.ACTIVE, true, BASE_TIME.plusSeconds(10));
        SavedPaymentMethod pendingEarlier = method(
                UUID.fromString("00000000-0000-0000-0000-000000000000"),
                PaymentMethodStatus.PENDING,
                false,
                BASE_TIME
        );
        SavedPaymentMethod promoted = method(
                promotedId, PaymentMethodStatus.ACTIVE, false, BASE_TIME.plusSeconds(20));
        SavedPaymentMethod tiedLater = method(
                tiedLaterId, PaymentMethodStatus.ACTIVE, false, BASE_TIME.plusSeconds(20));
        when(paymentMethodRepository.findByIdAndCustomerId(defaultId, CUSTOMER_ID))
                .thenReturn(Optional.of(defaultMethod));
        when(paymentMethodRepository.revoke(defaultId, CUSTOMER_ID)).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(tiedLater, defaultMethod, pendingEarlier, promoted));
        when(paymentMethodRepository.makeDefault(promotedId, CUSTOMER_ID)).thenReturn(1);

        store.revoke(defaultId, CUSTOMER_ID);

        verify(paymentMandateRepository).revokeByPaymentMethodId(defaultId);
        verify(paymentMethodRepository).makeDefault(promotedId, CUSTOMER_ID);
    }

    @Test
    void revokeDefaultLeavesNoDefaultWhenNoActiveCandidateExists() {
        UUID defaultId = UUID.randomUUID();
        SavedPaymentMethod defaultMethod = method(
                defaultId, PaymentMethodStatus.ACTIVE, true, BASE_TIME);
        when(paymentMethodRepository.findByIdAndCustomerId(defaultId, CUSTOMER_ID))
                .thenReturn(Optional.of(defaultMethod));
        when(paymentMethodRepository.revoke(defaultId, CUSTOMER_ID)).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID)).thenReturn(List.of(
                defaultMethod,
                method(UUID.randomUUID(), PaymentMethodStatus.PENDING, false, BASE_TIME),
                method(UUID.randomUUID(), PaymentMethodStatus.REVOKED, false, BASE_TIME)
        ));

        store.revoke(defaultId, CUSTOMER_ID);

        verify(paymentMethodRepository, never()).makeDefault(any(), any());
    }

    @Test
    void revokeDefaultRejectsWhenPromotionUpdateFails() {
        UUID defaultId = UUID.randomUUID();
        UUID candidateId = UUID.randomUUID();
        SavedPaymentMethod defaultMethod = method(
                defaultId, PaymentMethodStatus.ACTIVE, true, BASE_TIME);
        SavedPaymentMethod candidate = method(
                candidateId, PaymentMethodStatus.ACTIVE, false, BASE_TIME.plusSeconds(1));
        when(paymentMethodRepository.findByIdAndCustomerId(defaultId, CUSTOMER_ID))
                .thenReturn(Optional.of(defaultMethod));
        when(paymentMethodRepository.revoke(defaultId, CUSTOMER_ID)).thenReturn(1);
        when(paymentMethodRepository.findByCustomerId(CUSTOMER_ID))
                .thenReturn(List.of(defaultMethod, candidate));
        when(paymentMethodRepository.makeDefault(candidateId, CUSTOMER_ID)).thenReturn(0);

        assertThrows(IllegalStateException.class,
                () -> store.revoke(defaultId, CUSTOMER_ID));
    }

    @Test
    void markFailedLocksCustomerAndRevokesPendingMandateWhenUpdated() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findById(methodId))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.PENDING, false, BASE_TIME)));
        when(paymentMethodRepository.markFailed(methodId)).thenReturn(1);

        store.markFailed(methodId);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMethodRepository).markFailed(methodId);
        verify(paymentMandateRepository).revokePendingByPaymentMethodId(methodId);
    }

    @Test
    void markFailedSkipsMandateRevocationWhenMethodIsNoLongerPending() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findById(methodId))
                .thenReturn(Optional.of(method(
                        methodId, PaymentMethodStatus.PENDING, false, BASE_TIME)));
        when(paymentMethodRepository.markFailed(methodId)).thenReturn(0);

        store.markFailed(methodId);

        verify(paymentMethodRepository).lockCustomer(CUSTOMER_ID);
        verify(paymentMandateRepository, never()).revokePendingByPaymentMethodId(any());
    }

    @Test
    void markFailedSkipsLockWhenMethodDoesNotExist() {
        UUID methodId = UUID.randomUUID();
        when(paymentMethodRepository.findById(methodId)).thenReturn(Optional.empty());
        when(paymentMethodRepository.markFailed(methodId)).thenReturn(0);

        store.markFailed(methodId);

        verify(paymentMethodRepository, never()).lockCustomer(any());
        verify(paymentMandateRepository, never()).revokePendingByPaymentMethodId(any());
    }

    private PaymentMethodDetails activeDetails() {
        return new PaymentMethodDetails(
                PROVIDER_TOKEN,
                CUSTOMER_ID.toString(),
                "provider_mandate_1",
                "nti_1",
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                new CardDetails("visa", "4242", 12, 2030, null, "fp_1"),
                "UNSCHEDULED",
                "2026-12"
        );
    }

    private SavedPaymentMethod method(
            UUID id,
            PaymentMethodStatus status,
            boolean defaultMethod,
            Instant createdAt
    ) {
        return new SavedPaymentMethod(
                id,
                CUSTOMER_ID,
                "MOCK_PSP",
                CUSTOMER_ID.toString(),
                PROVIDER_TOKEN,
                "PSP_TOKEN",
                "visa",
                "4242",
                12,
                2030,
                null,
                null,
                "fp_1",
                status,
                null,
                "setup:" + id,
                defaultMethod,
                createdAt,
                null,
                null
        );
    }

    private PaymentMandate mandate(
            UUID methodId,
            UUID mandateId,
            MandateStatus status
    ) {
        return new PaymentMandate(
                mandateId,
                methodId,
                status == MandateStatus.PENDING ? null : "provider_mandate_1",
                MandateType.UNSCHEDULED,
                status,
                BASE_TIME,
                "127.0.0.1",
                "agent",
                "2026-12",
                status == MandateStatus.PENDING ? null : "nti_1",
                status == MandateStatus.PENDING ? "PENDING" : "NOT_REQUIRED",
                null,
                null,
                null,
                null,
                null,
                null,
                BASE_TIME
        );
    }
}
