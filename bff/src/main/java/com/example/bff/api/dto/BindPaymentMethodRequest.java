package com.example.bff.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BindPaymentMethodRequest(
        @NotBlank @Size(max = 255) String providerPaymentMethodId
) {
}
