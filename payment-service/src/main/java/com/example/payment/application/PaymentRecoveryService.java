package com.example.payment.application;

import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.gateway.PaymentGatewayResult;
import com.example.payment.gateway.PaymentLookupResult;
import com.example.payment.gateway.PermanentPaymentGatewayException;
import com.example.payment.gateway.TransientPaymentGatewayException;
import com.example.payment.gateway.UnknownPaymentOutcomeException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.util.Locale;

@Service
public class PaymentRecoveryService {

    private final PaymentGateway paymentGateway;
    private final PaymentChargeFactory chargeFactory;
    private final MeterRegistry meterRegistry;

    public PaymentRecoveryService(
            PaymentGateway paymentGateway,
            PaymentChargeFactory chargeFactory,
            MeterRegistry meterRegistry
    ) {
        this.paymentGateway = paymentGateway;
        this.chargeFactory = chargeFactory;
        this.meterRegistry = meterRegistry;
    }

    public PaymentLookupResult lookup(PaymentAttempt attempt, String source) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String result = "unknown";
        try {
            PaymentLookupResult lookup = paymentGateway.lookupCharge(
                    chargeFactory.create(attempt),
                    attempt.idempotencyKey()
            );
            if (lookup == null || lookup.status() == null) {
                result = "unknown";
            } else {
                result = lookup.status().name().toLowerCase(Locale.ROOT);
            }
            return lookup;
        } catch (TransientPaymentGatewayException exception) {
            result = "transient";
            throw exception;
        } catch (UnknownPaymentOutcomeException exception) {
            result = "unknown";
            throw exception;
        } catch (PermanentPaymentGatewayException exception) {
            result = "permanent";
            throw exception;
        } finally {
            meterRegistry.counter(
                    "payments.gateway.lookup",
                    "source", source,
                    "result", result
            ).increment();
            sample.stop(Timer.builder("payments.gateway.lookup.duration")
                    .tag("source", source)
                    .tag("result", result)
                    .register(meterRegistry));
        }
    }

    public PaymentGatewayResult charge(PaymentAttempt attempt) {
        return paymentGateway.charge(
                chargeFactory.create(attempt),
                attempt.idempotencyKey()
        );
    }
}
