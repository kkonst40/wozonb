package com.example.cart.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record MergeCartItemRequest(
        @NotNull UUID productId,
        @NotNull @Min(1) @Max(999) Integer quantity
) {
}
