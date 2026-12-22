package com.example.payment.application;

import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.gateway.PaymentMethodDetails;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.UUID;

@Service
public class PaymentMethodStore {

    private final PaymentMethodRepository paymentMethodRepository;
    private final PaymentMandateRepository paymentMandateRepository;

    public PaymentMethodStore(
            PaymentMethodRepository paymentMethodRepository,
            PaymentMandateRepository paymentMandateRepository
    ) {
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentMandateRepository = paymentMandateRepository;
    }

    @Transactional
    public void createActive(SavedPaymentMethod method, PaymentMandate mandate) {
        paymentMethodRepository.lockCustomer(method.customerId());
        boolean defaultMethod = paymentMethodRepository.findByCustomerId(method.customerId()).stream()
                .noneMatch(existing -> existing.status() == PaymentMethodStatus.ACTIVE
                        && existing.defaultMethod());
        SavedPaymentMethod stored = method.defaultMethod() == defaultMethod
                ? method
                : withDefault(method, defaultMethod);
        paymentMethodRepository.insert(stored);
        paymentMandateRepository.insert(mandate);
    }

    @Transactional
    public void createPending(SavedPaymentMethod method, PaymentMandate mandate) {
        paymentMethodRepository.lockCustomer(method.customerId());
        SavedPaymentMethod stored = method.defaultMethod() ? withDefault(method, false) : method;
        paymentMethodRepository.insert(stored);
        paymentMandateRepository.insert(mandate);
    }

    @Transactional
    public PaymentMandate activate(UUID methodId, UUID customerId, PaymentMethodDetails details) {
        paymentMethodRepository.lockCustomer(customerId);
        if (paymentMethodRepository.activate(methodId) != 1) {
            throw new IllegalStateException("Payment method is no longer pending: " + methodId);
        }

        PaymentMandate mandate = paymentMandateRepository.findByPaymentMethodId(methodId)
                .orElseThrow(() -> new IllegalStateException("Pending mandate is missing: " + methodId));
        if (paymentMandateRepository.activate(
                mandate.id(),
                details.providerMandateId(),
                details.networkTransactionId()
        ) != 1) {
            throw new IllegalStateException("Payment mandate is no longer pending: " + mandate.id());
        }

        boolean hasAnotherDefault = paymentMethodRepository.findByCustomerId(customerId).stream()
                .anyMatch(method -> !method.id().equals(methodId)
                        && method.status() == PaymentMethodStatus.ACTIVE
                        && method.defaultMethod());
        if (!hasAnotherDefault) {
            if (paymentMethodRepository.makeDefault(methodId, customerId) != 1) {
                throw new IllegalStateException("Payment method could not be made default: " + methodId);
            }
        }

        return paymentMandateRepository.findActiveByPaymentMethodId(methodId)
                .orElseThrow(() -> new IllegalStateException("Active mandate is missing: " + methodId));
    }

    @Transactional
    public void markFailed(UUID methodId) {
        paymentMethodRepository.findById(methodId)
                .ifPresent(method -> paymentMethodRepository.lockCustomer(method.customerId()));
        if (paymentMethodRepository.markFailed(methodId) != 1) {
            return;
        }
        paymentMandateRepository.revokePendingByPaymentMethodId(methodId);
    }

    @Transactional
    public void selectDefault(UUID methodId, UUID customerId) {
        paymentMethodRepository.lockCustomer(customerId);
        SavedPaymentMethod method = paymentMethodRepository.findByIdAndCustomerId(methodId, customerId)
                .orElseThrow(() -> new PaymentMethodNotFoundException(methodId));
        if (method.status() != PaymentMethodStatus.ACTIVE) {
            throw new PaymentMethodStateException(
                    "Payment method cannot be made default in status " + method.status()
            );
        }
        if (method.defaultMethod()) {
            return;
        }
        if (paymentMethodRepository.makeDefault(methodId, customerId) != 1) {
            throw new PaymentMethodStateException("Payment method is no longer active: " + methodId);
        }
    }

    @Transactional
    public void revoke(UUID methodId, UUID customerId) {
        paymentMethodRepository.lockCustomer(customerId);
        SavedPaymentMethod method = paymentMethodRepository.findByIdAndCustomerId(methodId, customerId)
                .orElseThrow(() -> new PaymentMethodNotFoundException(methodId));
        if (method.status() == PaymentMethodStatus.REVOKED) {
            return;
        }
        if (method.status() != PaymentMethodStatus.ACTIVE
                && method.status() != PaymentMethodStatus.PENDING) {
            throw new PaymentMethodStateException(
                    "Payment method cannot be revoked in status " + method.status()
            );
        }
        if (paymentMethodRepository.revoke(methodId, customerId) != 1) {
            throw new IllegalStateException("Payment method could not be revoked: " + methodId);
        }
        paymentMandateRepository.revokeByPaymentMethodId(methodId);
        if (method.defaultMethod()) {
            paymentMethodRepository.findByCustomerId(customerId).stream()
                    .filter(candidate -> candidate.status() == PaymentMethodStatus.ACTIVE
                            && !candidate.id().equals(methodId))
                    .min(Comparator.comparing(SavedPaymentMethod::createdAt)
                            .thenComparing(SavedPaymentMethod::id))
                    .ifPresent(candidate -> {
                        if (paymentMethodRepository.makeDefault(candidate.id(), customerId) != 1) {
                            throw new IllegalStateException(
                                    "Default payment method candidate could not be promoted: " + candidate.id()
                            );
                        }
                    });
        }
    }

    private SavedPaymentMethod withDefault(SavedPaymentMethod method, boolean defaultMethod) {
        return new SavedPaymentMethod(
                method.id(),
                method.customerId(),
                method.provider(),
                method.providerCustomerId(),
                method.providerPaymentMethodId(),
                method.tokenType(),
                method.brand(),
                method.last4(),
                method.expMonth(),
                method.expYear(),
                method.cardholderName(),
                method.billingCountry(),
                method.fingerprint(),
                method.status(),
                method.providerChallengeId(),
                method.idempotencyKey(),
                defaultMethod,
                method.createdAt(),
                method.lastUsedAt(),
                method.revokedAt()
        );
    }
}
