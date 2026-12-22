package com.example.product.api.dto;

import com.example.product.application.ProductService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record SetStockRequest(
        @NotNull @PositiveOrZero @Max(ProductService.MAX_QUANTITY) Integer onHand,
        @NotBlank @Size(max = 500) String reason,
        @NotNull @PositiveOrZero Long stockVersion
) {
}
