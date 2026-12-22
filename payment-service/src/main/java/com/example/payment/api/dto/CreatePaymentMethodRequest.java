package com.example.payment.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreatePaymentMethodRequest(
        @NotNull UUID customerId,
        @NotBlank String providerPaymentMethodId,
        @NotNull @Valid MandateRequest mandate
) {

    public record MandateRequest(
            @NotBlank String type,
            @NotBlank String termsVersion,
            Long maxAmountMinor,
            String currency,
            String frequency
    ) {
    }
}
