package com.example.payment.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Component("stubPaymentGateway")
public class StubPaymentGateway implements PaymentGateway {

    private final int failuresBeforeSuccess;
    private final int responsesToLoseAfterCharge;
    private final ConcurrentMap<String, Integer> attemptsByKey = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, AtomicInteger> lostResponsesByKey = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ProcessedCharge> processedCharges = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, StubPaymentMethod> paymentMethods = new ConcurrentHashMap<>();

    @Autowired
    public StubPaymentGateway(
            @Value("${app.gateway.stub.fail-first-attempts:0}") int failuresBeforeSuccess,
            @Value("${app.gateway.stub.lose-responses-after-charge:0}") int responsesToLoseAfterCharge
    ) {
        if (failuresBeforeSuccess < 0 || responsesToLoseAfterCharge < 0) {
            throw new IllegalArgumentException("Stub gateway failure counts cannot be negative");
        }
        this.failuresBeforeSuccess = failuresBeforeSuccess;
        this.responsesToLoseAfterCharge = responsesToLoseAfterCharge;
        register("pm_stub_visa_4242", "visa", "4242", "mandate_stub_4242", "nti_stub_4242",
                GatewayPaymentMethodStatus.ACTIVE, null);
        register("pm_stub_declined", "visa", "0002", "mandate_stub_declined", "nti_stub_declined",
                GatewayPaymentMethodStatus.ACTIVE, null);
        register("pm_stub_3ds", "visa", "3220", null, null,
                GatewayPaymentMethodStatus.REQUIRES_ACTION, "challenge_stub_3ds");
    }

    public StubPaymentGateway(int failuresBeforeSuccess) {
        this(failuresBeforeSuccess, 0);
    }

    @Override
    public PaymentMethodDetails fetchPaymentMethod(String providerPaymentMethodId) {
        return details(requireMethod(providerPaymentMethodId));
    }

    @Override
    public synchronized PaymentMethodDetails confirmPaymentMethod(
            String providerPaymentMethodId,
            String challengeId
    ) {
        StubPaymentMethod method = requireMethod(providerPaymentMethodId);
        if (method.status() == GatewayPaymentMethodStatus.ACTIVE) {
            return details(method);
        }
        if (challengeId == null || !challengeId.equals(method.challengeId())) {
            throw new PermanentPaymentGatewayException("3DS challenge id does not match");
        }
        StubPaymentMethod active = new StubPaymentMethod(
                method.id(),
                method.card(),
                "mandate_" + method.id(),
                "nti_" + method.id(),
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                method.mandateType(),
                method.termsVersion()
        );
        paymentMethods.put(method.id(), active);
        return details(active);
    }

    @Override
    public PaymentGatewayResult charge(PaymentCharge charge, String idempotencyKey) {
        ProcessedCharge processedCharge = processedCharges.get(idempotencyKey);
        if (processedCharge != null) {
            if (shouldLoseResponse(idempotencyKey)) {
                throw new TransientPaymentGatewayException(
                        "Simulated lost gateway response after charge was recorded"
                );
            }
            return existingResult(processedCharge, charge);
        }

        StubPaymentMethod method = requireMethod(charge.paymentMethodId());
        if (method.status() != GatewayPaymentMethodStatus.ACTIVE) {
            throw new PermanentPaymentGatewayException("Payment method is not active");
        }
        if (charge.mandateId() == null || !charge.mandateId().equals(method.mandateId())) {
            throw new PermanentPaymentGatewayException("Payment mandate does not match the payment method");
        }
        if (!method.mandateType().equals(charge.storedCredentialReason())) {
            throw new PermanentPaymentGatewayException("Stored credential reason does not match mandate");
        }
        if ("MERCHANT".equals(charge.initiator())
                && (charge.initialNetworkTransactionId() == null
                || !charge.initialNetworkTransactionId().equals(method.networkTransactionId()))) {
            throw new PermanentPaymentGatewayException("Previous transaction id is required");
        }

        int attempt = attemptsByKey.merge(idempotencyKey, 1, Integer::sum);
        if (attempt <= failuresBeforeSuccess) {
            throw new TransientPaymentGatewayException("Simulated temporary gateway failure");
        }

        PaymentGatewayResult result;
        if ("pm_stub_declined".equals(charge.paymentMethodId())) {
            result = new PaymentGatewayResult(
                    PaymentGatewayResult.Status.DECLINED,
                    "stub-" + idempotencyKey,
                    "stub_pay_" + idempotencyKey,
                    null,
                    "insufficient_funds",
                    "nti_" + idempotencyKey,
                    method.card(),
                    "NOT_REQUIRED"
            );
        } else {
            result = new PaymentGatewayResult(
                    PaymentGatewayResult.Status.APPROVED,
                    "stub-" + idempotencyKey,
                    "stub_pay_" + idempotencyKey,
                    "A1B2C3",
                    null,
                    "nti_" + idempotencyKey,
                    method.card(),
                    "NOT_REQUIRED"
            );
        }
        ProcessedCharge newCharge = new ProcessedCharge(charge, result);
        ProcessedCharge previousCharge = processedCharges.putIfAbsent(idempotencyKey, newCharge);
        PaymentGatewayResult storedResult = previousCharge == null ? result : existingResult(previousCharge, charge);
        if (shouldLoseResponse(idempotencyKey)) {
            throw new TransientPaymentGatewayException(
                    "Simulated lost gateway response after charge was recorded"
            );
        }
        return storedResult;
    }

    @Override
    public PaymentLookupResult lookupCharge(PaymentCharge expectedCharge, String idempotencyKey) {
        ProcessedCharge processedCharge = processedCharges.get(idempotencyKey);
        if (processedCharge == null) {
            return PaymentLookupResult.notFound();
        }
        if (!processedCharge.charge().equals(expectedCharge)) {
            throw new UnknownPaymentOutcomeException(
                    "Stored charge request does not match the reconciliation request"
            );
        }
        return PaymentLookupResult.found(processedCharge.result());
    }

    private boolean shouldLoseResponse(String idempotencyKey) {
        int responseNumber = lostResponsesByKey
                .computeIfAbsent(idempotencyKey, ignored -> new AtomicInteger())
                .getAndIncrement();
        return responseNumber < responsesToLoseAfterCharge;
    }

    private PaymentGatewayResult existingResult(ProcessedCharge processedCharge, PaymentCharge charge) {
        if (!processedCharge.charge().equals(charge)) {
            throw new PermanentPaymentGatewayException(
                    "Idempotency key was reused with a different payment request"
            );
        }
        return processedCharge.result();
    }

    private StubPaymentMethod requireMethod(String providerPaymentMethodId) {
        if (providerPaymentMethodId == null) {
            throw new PermanentPaymentGatewayException("Unknown payment method: null");
        }
        StubPaymentMethod method = paymentMethods.get(providerPaymentMethodId);
        if (method == null && providerPaymentMethodId.startsWith("pm_test_")) {
            method = testMethod(providerPaymentMethodId);
            StubPaymentMethod previous = paymentMethods.putIfAbsent(providerPaymentMethodId, method);
            if (previous != null) {
                method = previous;
            }
        }
        if (method == null) {
            throw new PermanentPaymentGatewayException(
                    "Unknown payment method: " + providerPaymentMethodId
            );
        }
        return method;
    }

    private PaymentMethodDetails details(StubPaymentMethod method) {
        return new PaymentMethodDetails(
                method.id(),
                null,
                method.mandateId(),
                method.networkTransactionId(),
                method.status(),
                method.challengeId(),
                method.card(),
                method.mandateType(),
                method.termsVersion()
        );
    }

    private StubPaymentMethod testMethod(String id) {
        if (id.contains("declined")) {
            return new StubPaymentMethod(
                    id,
                    new CardDetails("visa", "0002", 12, 2030, null, "fp_" + id),
                    "mandate_test_" + id,
                    "nti_test_" + id,
                    GatewayPaymentMethodStatus.ACTIVE,
                    null,
                    "UNSCHEDULED",
                    "2026-12"
            );
        }
        if (id.contains("3ds")) {
            return new StubPaymentMethod(
                    id,
                    new CardDetails("visa", "3220", 12, 2030, null, "fp_" + id),
                    null,
                    null,
                    GatewayPaymentMethodStatus.REQUIRES_ACTION,
                    "challenge_" + id,
                    "UNSCHEDULED",
                    "2026-12"
            );
        }
        return new StubPaymentMethod(
                id,
                new CardDetails("visa", "4242", 12, 2030, null, "fp_" + id),
                "mandate_test_" + id,
                "nti_test_" + id,
                GatewayPaymentMethodStatus.ACTIVE,
                null,
                "UNSCHEDULED",
                "2026-12"
        );
    }

    private void register(
            String id,
            String brand,
            String last4,
            String mandateId,
            String networkTransactionId,
            GatewayPaymentMethodStatus status,
            String challengeId
    ) {
        paymentMethods.put(id, new StubPaymentMethod(
                id,
                new CardDetails(brand, last4, 12, 2030, null, "fp_" + id),
                mandateId,
                networkTransactionId,
                status,
                challengeId,
                "UNSCHEDULED",
                "2026-12"
        ));
    }

    private record StubPaymentMethod(
            String id,
            CardDetails card,
            String mandateId,
            String networkTransactionId,
            GatewayPaymentMethodStatus status,
            String challengeId,
            String mandateType,
            String termsVersion
    ) {
    }

    private record ProcessedCharge(PaymentCharge charge, PaymentGatewayResult result) {
    }
}
