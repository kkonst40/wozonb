package com.example.payment.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Locale;

public final class PaymentMandateRules {

    private PaymentMandateRules() {
    }

    public static String validateCharge(PaymentMandate mandate, BigDecimal amount, String currency, Instant now) {
        if (mandate == null || mandate.status() != MandateStatus.ACTIVE) {
            return "Payment mandate is not active";
        }
        if (mandate.type() != MandateType.UNSCHEDULED) {
            return "Only UNSCHEDULED payment mandates are supported";
        }
        if (mandate.providerMandateId() == null || mandate.providerMandateId().isBlank()) {
            return "Provider mandate id is missing";
        }
        if (mandate.initialNetworkTransactionId() == null
                || mandate.initialNetworkTransactionId().isBlank()) {
            return "Initial network transaction id is missing";
        }
        if (mandate.expiresAt() != null && !mandate.expiresAt().isAfter(now)) {
            return "Payment mandate has expired";
        }
        if (mandate.nextChargeAt() != null && mandate.nextChargeAt().isAfter(now)) {
            return "Payment mandate is not yet due";
        }
        if (mandate.frequency() != null && !mandate.frequency().isBlank()) {
            return "Frequency is not supported for UNSCHEDULED mandates";
        }
        if (mandate.currency() != null && !mandate.currency().equalsIgnoreCase(currency)) {
            return "Payment currency does not match the mandate";
        }
        if (mandate.maxAmountMinor() != null) {
            String limitCurrency = mandate.currency() == null ? currency : mandate.currency();
            int fractionDigits;
            try {
                fractionDigits = Currency.getInstance(limitCurrency.toUpperCase(Locale.ROOT))
                        .getDefaultFractionDigits();
            } catch (IllegalArgumentException exception) {
                return "Mandate has an unsupported currency";
            }
            if (fractionDigits < 0) {
                return "Mandate has an unsupported currency";
            }
            try {
                long amountMinor = amount.movePointRight(fractionDigits).longValueExact();
                if (amountMinor > mandate.maxAmountMinor()) {
                    return "Payment amount exceeds the mandate limit";
                }
            } catch (ArithmeticException exception) {
                return "Payment amount cannot be represented in the mandate currency";
            }
        }
        return null;
    }
}
