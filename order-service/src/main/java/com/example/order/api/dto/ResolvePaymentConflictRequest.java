package com.example.order.api.dto;

import com.example.order.application.PaymentConflictResolution;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ResolvePaymentConflictRequest(
        @NotNull PaymentConflictResolution resolution,
        @NotBlank @Size(max = 255) String operator,
        @NotBlank @Size(max = 1000) String note
) {
}
