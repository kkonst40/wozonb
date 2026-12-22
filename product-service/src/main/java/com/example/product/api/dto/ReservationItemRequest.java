package com.example.product.api.dto;

import com.example.product.application.ProductService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

public record ReservationItemRequest(
        @NotNull UUID productId,
        @Positive @Max(ProductService.MAX_QUANTITY) int quantity
) {
}
