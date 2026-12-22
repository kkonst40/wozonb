package com.example.payment.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class PaymentMandateRulesTest {

    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");

    @Test
    void rejectsNullMandate() {
        assertEquals(
                "Payment mandate is not active",
                PaymentMandateRules.validateCharge(null, new BigDecimal("10.00"), "USD", NOW)
        );
    }

    @Test
    void rejectsNonActiveMandates() {
        assertEquals(
                "Payment mandate is not active",
                validate(mandate(MandateStatus.PENDING, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, null, null), "10.00", "USD")
        );
        assertEquals(
                "Payment mandate is not active",
                validate(mandate(MandateStatus.REVOKED, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, null, null), "10.00", "USD")
        );
    }

    @Test
    void rejectsNonUnscheduledMandates() {
        assertEquals(
                "Only UNSCHEDULED payment mandates are supported",
                validate(mandate(MandateStatus.ACTIVE, MandateType.RECURRING, "m", "nti",
                        null, "USD", null, null, null), "10.00", "USD")
        );
    }

    @Test
    void rejectsMissingProviderMandateId() {
        assertEquals(
                "Provider mandate id is missing",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, null, "nti",
                        null, "USD", null, null, null), "10.00", "USD")
        );
        assertEquals(
                "Provider mandate id is missing",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "  ", "nti",
                        null, "USD", null, null, null), "10.00", "USD")
        );
    }

    @Test
    void rejectsMissingInitialNetworkTransactionId() {
        assertEquals(
                "Initial network transaction id is missing",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", null,
                        null, "USD", null, null, null), "10.00", "USD")
        );
        assertEquals(
                "Initial network transaction id is missing",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", " ",
                        null, "USD", null, null, null), "10.00", "USD")
        );
    }

    @Test
    void mandateExpiringExactlyNowIsExpired() {
        assertEquals(
                "Payment mandate has expired",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, null, NOW), "10.00", "USD")
        );
    }

    @Test
    void mandateExpiringInTheFutureIsAllowed() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, "USD", null, null, NOW.plusSeconds(1)), "10.00", "USD"));
    }

    @Test
    void expiredMandateIsRejected() {
        assertEquals(
                "Payment mandate has expired",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, null, NOW.minusSeconds(1)), "10.00", "USD")
        );
    }

    @Test
    void mandateDueInTheFutureIsRejected() {
        assertEquals(
                "Payment mandate is not yet due",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, NOW.plusSeconds(1), null), "10.00", "USD")
        );
    }

    @Test
    void mandateDueExactlyNowIsAllowed() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, "USD", null, NOW, null), "10.00", "USD"));
    }

    @Test
    void nonBlankFrequencyIsRejected() {
        assertEquals(
                "Frequency is not supported for UNSCHEDULED mandates",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", "WEEKLY", null, null), "10.00", "USD")
        );
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, "USD", "  ", null, null), "10.00", "USD"));
    }

    @Test
    void currencyMustMatchTheMandateCaseInsensitively() {
        assertEquals(
                "Payment currency does not match the mandate",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        null, "USD", null, null, null), "10.00", "EUR")
        );
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, "USD", null, null, null), "10.00", "usd"));
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, null, null, null, null), "10.00", "USD"));
    }

    @Test
    void amountEqualToMandateLimitIsAllowed() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1000L, "USD", null, null, null), "10.00", "USD"));
    }

    @Test
    void amountAboveMandateLimitIsRejected() {
        assertEquals(
                "Payment amount exceeds the mandate limit",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        1000L, "USD", null, null, null), "10.01", "USD")
        );
    }

    @Test
    void zeroAndNegativeAmountsPassTheLimitRuleButAreNotGuardedHere() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1000L, "USD", null, null, null), "0.00", "USD"));
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1000L, "USD", null, null, null), "-5.00", "USD"));
    }

    @Test
    void amountWithFractionalMinorUnitsCannotBeRepresented() {
        assertEquals(
                "Payment amount cannot be represented in the mandate currency",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        100000L, "USD", null, null, null), "10.005", "USD")
        );
    }

    @Test
    void amountWithTrailingZeroScaleCanBeRepresented() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1050L, "USD", null, null, null), "10.500", "USD"));
    }

    @Test
    void unsupportedCurrencyIsRejected() {
        assertEquals(
                "Mandate has an unsupported currency",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        1000L, "NOT_A_CURRENCY", null, null, null), "10.00", "NOT_A_CURRENCY")
        );
    }

    @Test
    void zeroFractionCurrencyUsesWholeUnitsForTheLimit() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1000L, "JPY", null, null, null), "1000", "JPY"));
        assertEquals(
                "Payment amount cannot be represented in the mandate currency",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        1000L, "JPY", null, null, null), "1000.5", "JPY")
        );
    }

    @Test
    void threeFractionCurrencyUsesThousandthsForTheLimit() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                1000L, "KWD", null, null, null), "1.000", "KWD"));
        assertEquals(
                "Payment amount cannot be represented in the mandate currency",
                validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                        1000L, "KWD", null, null, null), "1.0001", "KWD")
        );
    }

    @Test
    void missingLimitSkipsMinorUnitConversion() {
        assertNull(validate(mandate(MandateStatus.ACTIVE, MandateType.UNSCHEDULED, "m", "nti",
                null, "USD", null, null, null), "10.005", "USD"));
    }

    private String validate(PaymentMandate mandate, String amount, String currency) {
        return PaymentMandateRules.validateCharge(mandate, new BigDecimal(amount), currency, NOW);
    }

    private PaymentMandate mandate(
            MandateStatus status,
            MandateType type,
            String providerMandateId,
            String networkTransactionId,
            Long maxAmountMinor,
            String currency,
            String frequency,
            Instant nextChargeAt,
            Instant expiresAt
    ) {
        return new PaymentMandate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                providerMandateId,
                type,
                status,
                NOW,
                "127.0.0.1",
                "test-agent",
                "2026-12",
                networkTransactionId,
                "NOT_REQUIRED",
                maxAmountMinor,
                currency,
                frequency,
                nextChargeAt,
                expiresAt,
                null,
                NOW
        );
    }
}
