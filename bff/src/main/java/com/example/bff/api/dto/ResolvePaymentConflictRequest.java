package com.example.bff.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ResolvePaymentConflictRequest(
        @NotBlank
        @Pattern(regexp = "ACKNOWLEDGED|REFUND_CONFIRMED")
        String resolution,
        @NotBlank @Size(max = 255) String operator,
        @NotBlank @Size(max = 1000) String note
) {
}
