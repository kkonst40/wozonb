package com.example.payment.application;

import com.example.payment.api.dto.CreatePaymentMethodRequest;
import com.example.payment.api.dto.PaymentMethodResponse;
import com.example.payment.domain.CardExpiry;
import com.example.payment.domain.MandateStatus;
import com.example.payment.domain.MandateType;
import com.example.payment.domain.PaymentMandate;
import com.example.payment.domain.PaymentMethodStatus;
import com.example.payment.domain.SavedPaymentMethod;
import com.example.payment.gateway.GatewayPaymentMethodStatus;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.gateway.PaymentMethodDetails;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.repository.PaymentMandateRepository;
import com.example.payment.repository.PaymentMethodRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class PaymentMethodService {

    private static final String PROVIDER = "MOCK_PSP";
    private static final String TOKEN_TYPE = "PSP_TOKEN";
    private static final String AUTHENTICATION_STATUS = "NOT_REQUIRED";

    private final PaymentGateway paymentGateway;
    private final PaymentMethodRepository paymentMethodRepository;
    private final PaymentMandateRepository paymentMandateRepository;
    private final PaymentMethodStore paymentMethodStore;
    private final MeterRegistry meterRegistry;

    public PaymentMethodService(
            PaymentGateway paymentGateway,
            PaymentMethodRepository paymentMethodRepository,
            PaymentMandateRepository paymentMandateRepository,
            PaymentMethodStore paymentMethodStore,
            MeterRegistry meterRegistry
    ) {
        this.paymentGateway = paymentGateway;
        this.paymentMethodRepository = paymentMethodRepository;
        this.paymentMandateRepository = paymentMandateRepository;
        this.paymentMethodStore = paymentMethodStore;
        this.meterRegistry = meterRegistry;
    }

    public PaymentMethodResponse bind(
            CreatePaymentMethodRequest request,
            String idempotencyKey,
            String consentIp,
            String userAgent
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("Idempotency-Key header is required");
        }
        MandateType mandateType = parseMandateType(request.mandate().type());
        validateMandateRequest(request.mandate());

        var existingByKey = paymentMethodRepository.findByIdempotencyKey(idempotencyKey);
        if (existingByKey.isPresent()) {
            return replayIfSameRequest(existingByKey.get(), request, mandateType);
        }

        PaymentMethodDetails details = paymentGateway.fetchPaymentMethod(
                request.providerPaymentMethodId()
        );
        validateDetails(request, mandateType, details);

        var existingByToken = paymentMethodRepository.findByProviderPaymentMethodId(
                request.providerPaymentMethodId()
        );
        if (existingByToken.isPresent()) {
            SavedPaymentMethod existing = existingByToken.get();
            if (!existing.customerId().equals(request.customerId())) {
                throw new PaymentMethodBindingException(
                        "Payment method is already bound to another customer"
                );
            }
            return replayIfSameRequest(existing, request, mandateType);
        }

        UUID paymentMethodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        Instant now = Instant.now();
        boolean active = details.status() == GatewayPaymentMethodStatus.ACTIVE;
        boolean defaultMethod = active && paymentMethodRepository.findByCustomerId(request.customerId()).stream()
                .noneMatch(existing -> existing.status() == PaymentMethodStatus.ACTIVE
                        && existing.defaultMethod());
        SavedPaymentMethod method = new SavedPaymentMethod(
                paymentMethodId,
                request.customerId(),
                PROVIDER,
                details.providerCustomerId() == null || details.providerCustomerId().isBlank()
                        ? request.customerId().toString()
                        : details.providerCustomerId(),
                details.providerPaymentMethodId(),
                TOKEN_TYPE,
                details.card().brand(),
                details.card().last4(),
                details.card().expMonth(),
                details.card().expYear(),
                null,
                details.card().billingCountry(),
                details.card().fingerprint(),
                active ? PaymentMethodStatus.ACTIVE : PaymentMethodStatus.PENDING,
                active ? null : details.challengeId(),
                idempotencyKey,
                defaultMethod,
                now,
                null,
                null
        );

        PaymentMandate mandate = new PaymentMandate(
                mandateId,
                paymentMethodId,
                active ? details.providerMandateId() : null,
                mandateType,
                active ? MandateStatus.ACTIVE : MandateStatus.PENDING,
                now,
                consentIp,
                userAgent,
                request.mandate().termsVersion(),
                active ? details.networkTransactionId() : null,
                active ? AUTHENTICATION_STATUS : "PENDING",
                request.mandate().maxAmountMinor(),
                normalizeCurrency(request.mandate().currency()),
                null,
                null,
                null,
                null,
                now
        );

        if (active) {
            try {
                paymentMethodStore.createActive(method, mandate);
            } catch (DataIntegrityViolationException exception) {
                var existing = findExisting(idempotencyKey, request.providerPaymentMethodId());
                if (existing.isPresent()) {
                    return replayIfSameRequest(existing.get(), request, mandateType);
                }
                if (!method.defaultMethod()) {
                    throw exception;
                }

                method = withDefault(method, false);
                try {
                    paymentMethodStore.createActive(method, mandate);
                } catch (DataIntegrityViolationException retryException) {
                    var racedExisting = findExisting(idempotencyKey, request.providerPaymentMethodId());
                    if (racedExisting.isPresent()) {
                        return replayIfSameRequest(racedExisting.get(), request, mandateType);
                    }
                    throw retryException;
                }
            }
            method = paymentMethodRepository.findByIdAndCustomerId(method.id(), request.customerId())
                    .orElse(method);
            meterRegistry.counter("payments.payment_methods.bound", "status", "ACTIVE").increment();
        } else {
            try {
                paymentMethodStore.createPending(method, mandate);
            } catch (DataIntegrityViolationException exception) {
                var existing = findExisting(idempotencyKey, request.providerPaymentMethodId());
                if (existing.isPresent()) {
                    return replayIfSameRequest(existing.get(), request, mandateType);
                }
                throw exception;
            }
            meterRegistry.counter("payments.payment_methods.bound", "status", "PENDING_3DS").increment();
        }

        return toResponse(method);
    }

    public PaymentMethodResponse confirm(UUID paymentMethodId, UUID customerId, String challengeId) {
        SavedPaymentMethod method = paymentMethodRepository
                .findByIdAndCustomerId(paymentMethodId, customerId)
                .orElseThrow(() -> new PaymentMethodNotFoundException(paymentMethodId));

        if (method.status() == PaymentMethodStatus.ACTIVE) {
            return toResponse(method);
        }
        if (method.status() != PaymentMethodStatus.PENDING) {
            throw new PaymentMethodBindingException(
                    "Payment method cannot be confirmed in status " + method.status()
            );
        }
        if (challengeId == null || challengeId.isBlank()
                || !challengeId.equals(method.providerChallengeId())) {
            throw new PaymentMethodBindingException("A valid 3DS challenge id is required");
        }
        if (CardExpiry.isExpired(method.expMonth(), method.expYear(), Instant.now())) {
            paymentMethodStore.markFailed(paymentMethodId);
            throw new PaymentMethodBindingException("Payment card is expired");
        }

        PaymentMethodDetails details;
        try {
            details = paymentGateway.confirmPaymentMethod(method.providerPaymentMethodId(), challengeId);
        } catch (PermanentPaymentGatewayException exception) {
            paymentMethodStore.markFailed(paymentMethodId);
            throw exception;
        }

        PaymentMandate mandate = paymentMandateRepository.findByPaymentMethodId(paymentMethodId)
                .orElseThrow(() -> new IllegalStateException("Payment mandate is missing: " + paymentMethodId));
        if (details == null
                || details.status() != GatewayPaymentMethodStatus.ACTIVE
                || !method.providerPaymentMethodId().equals(details.providerPaymentMethodId())
                || (details.providerCustomerId() != null
                        && !details.providerCustomerId().isBlank()
                        && !details.providerCustomerId().equals(customerId.toString()))
                || !MandateType.UNSCHEDULED.name().equals(details.mandateType())
                || !mandate.termsVersion().equals(details.termsVersion())
                || details.providerMandateId() == null
                || details.providerMandateId().isBlank()
                || details.networkTransactionId() == null
                || details.networkTransactionId().isBlank()) {
            paymentMethodStore.markFailed(paymentMethodId);
            throw new PaymentMethodBindingException("Payment gateway did not activate the payment method");
        }

        paymentMethodStore.activate(paymentMethodId, customerId, details);
        meterRegistry.counter("payments.payment_methods.bound", "status", "ACTIVE").increment();

        return paymentMethodRepository.findByIdAndCustomerId(paymentMethodId, customerId)
                .map(this::toResponse)
                .orElseThrow(() -> new PaymentMethodNotFoundException(paymentMethodId));
    }

    public PaymentMethodResponse get(UUID paymentMethodId, UUID customerId) {
        return paymentMethodRepository.findByIdAndCustomerId(paymentMethodId, customerId)
                .map(this::toResponse)
                .orElseThrow(() -> new PaymentMethodNotFoundException(paymentMethodId));
    }

    public List<PaymentMethodResponse> list(UUID customerId) {
        return paymentMethodRepository.findByCustomerId(customerId).stream()
                .map(this::toResponse)
                .toList();
    }

    public PaymentMethodResponse setDefault(UUID paymentMethodId, UUID customerId) {
        paymentMethodStore.selectDefault(paymentMethodId, customerId);
        return paymentMethodRepository.findByIdAndCustomerId(paymentMethodId, customerId)
                .map(this::toResponse)
                .orElseThrow(() -> new PaymentMethodNotFoundException(paymentMethodId));
    }

    public void revoke(UUID paymentMethodId, UUID customerId) {
        paymentMethodStore.revoke(paymentMethodId, customerId);
    }

    private void validateDetails(
            CreatePaymentMethodRequest request,
            MandateType requestedMandateType,
            PaymentMethodDetails details
    ) {
        if (details == null
                || details.providerPaymentMethodId() == null
                || details.providerPaymentMethodId().isBlank()
                || !request.providerPaymentMethodId().equals(details.providerPaymentMethodId())
                || details.status() == null
                || details.card() == null
                || details.card().brand() == null
                || details.card().last4() == null
                || details.card().expMonth() < 1
                || details.card().expMonth() > 12
                || details.card().expYear() < 2000) {
            throw new PaymentMethodBindingException("Payment gateway returned invalid payment method details");
        }
        if (CardExpiry.isExpired(details.card().expMonth(), details.card().expYear(), Instant.now())) {
            throw new PaymentMethodBindingException("Payment card is expired");
        }
        if (details.providerCustomerId() != null
                && !details.providerCustomerId().isBlank()
                && !details.providerCustomerId().equals(request.customerId().toString())) {
            throw new PaymentMethodBindingException("Payment method belongs to a different customer");
        }
        if (!requestedMandateType.name().equals(details.mandateType())
                || !request.mandate().termsVersion().equals(details.termsVersion())) {
            throw new PaymentMethodBindingException(
                    "Payment method mandate does not match the consent recorded by the payment gateway"
            );
        }
        if (details.status() == GatewayPaymentMethodStatus.ACTIVE) {
            if (details.providerMandateId() == null || details.providerMandateId().isBlank()
                    || details.networkTransactionId() == null
                    || details.networkTransactionId().isBlank()) {
                throw new PaymentMethodBindingException(
                        "Active payment method has no mandate or network transaction id"
                );
            }
        } else if (details.challengeId() == null || details.challengeId().isBlank()) {
            throw new PaymentMethodBindingException("Payment method requires action but has no challenge id");
        }
    }

    private void validateMandateRequest(CreatePaymentMethodRequest.MandateRequest mandate) {
        if (mandate.maxAmountMinor() != null && mandate.maxAmountMinor() <= 0) {
            throw new IllegalArgumentException("mandate.maxAmountMinor must be positive");
        }
        String currency = normalizeCurrency(mandate.currency());
        if (mandate.currency() != null && !mandate.currency().isBlank()
                && (currency == null || !currency.matches("[A-Z]{3}"))) {
            throw new IllegalArgumentException("mandate.currency must be a three-letter uppercase code");
        }
        if (mandate.maxAmountMinor() != null && currency == null) {
            throw new IllegalArgumentException("mandate.currency is required with maxAmountMinor");
        }
        if (mandate.frequency() != null && !mandate.frequency().isBlank()) {
            throw new IllegalArgumentException("frequency is not supported for UNSCHEDULED mandates");
        }
    }

    private PaymentMethodResponse replayIfSameRequest(
            SavedPaymentMethod existing,
            CreatePaymentMethodRequest request,
            MandateType requestedMandateType
    ) {
        if (!existing.customerId().equals(request.customerId())
                || !existing.providerPaymentMethodId().equals(request.providerPaymentMethodId())) {
            throw new PaymentMethodBindingException(
                    "Idempotency key was reused with a different payment method request"
            );
        }
        PaymentMandate mandate = paymentMandateRepository.findByPaymentMethodId(existing.id())
                .orElseThrow(() -> new PaymentMethodBindingException(
                        "Existing payment method has no recorded mandate"
                ));
        if (mandate.type() != requestedMandateType
                || !mandate.termsVersion().equals(request.mandate().termsVersion())
                || !Objects.equals(mandate.maxAmountMinor(), request.mandate().maxAmountMinor())
                || !Objects.equals(normalizeCurrency(mandate.currency()),
                        normalizeCurrency(request.mandate().currency()))
                || !Objects.equals(normalizeFrequency(mandate.frequency()),
                        normalizeFrequency(request.mandate().frequency()))) {
            throw new PaymentMethodBindingException(
                    "Payment method token is already bound with different mandate terms; use a new token"
            );
        }
        return toResponse(existing);
    }

    private java.util.Optional<SavedPaymentMethod> findExisting(
            String idempotencyKey,
            String providerPaymentMethodId
    ) {
        return paymentMethodRepository.findByIdempotencyKey(idempotencyKey)
                .or(() -> paymentMethodRepository.findByProviderPaymentMethodId(providerPaymentMethodId));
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

    private String normalizeCurrency(String currency) {
        return currency == null || currency.isBlank()
                ? null
                : currency.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeFrequency(String frequency) {
        return frequency == null || frequency.isBlank()
                ? null
                : frequency.trim().toUpperCase(Locale.ROOT);
    }

    private PaymentMethodResponse toResponse(SavedPaymentMethod method) {
        PaymentMandate mandate = paymentMandateRepository
                .findByPaymentMethodId(method.id())
                .orElse(null);
        PaymentMethodResponse.NextAction nextAction = method.status() == PaymentMethodStatus.PENDING
                && method.providerChallengeId() != null
                ? new PaymentMethodResponse.NextAction("CONFIRM_3DS", method.providerChallengeId())
                : null;
        String status = switch (method.status()) {
            case PENDING -> "PENDING_3DS";
            default -> method.status().name();
        };
        return new PaymentMethodResponse(
                method.id(),
                method.customerId(),
                method.brand(),
                method.last4(),
                method.expMonth(),
                method.expYear(),
                status,
                mandate == null ? null : mandate.id(),
                nextAction,
                method.defaultMethod(),
                method.createdAt(),
                method.revokedAt()
        );
    }

    private MandateType parseMandateType(String value) {
        try {
            MandateType mandateType = MandateType.valueOf(value.toUpperCase(Locale.ROOT));
            if (mandateType != MandateType.UNSCHEDULED) {
                throw new IllegalArgumentException("Only UNSCHEDULED mandates are supported");
            }
            return mandateType;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported mandate type: " + value, exception);
        }
    }
}
