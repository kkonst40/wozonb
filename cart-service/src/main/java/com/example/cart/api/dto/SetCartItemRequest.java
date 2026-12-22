package com.example.cart.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record SetCartItemRequest(
        @NotNull @Min(1) @Max(999) Integer quantity,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency
) {
}
