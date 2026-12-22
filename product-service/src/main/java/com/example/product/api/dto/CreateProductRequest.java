package com.example.product.api.dto;

import com.example.product.application.ProductService;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateProductRequest(
        @NotBlank @Pattern(regexp = "^[A-Z0-9][A-Z0-9_-]{1,63}$") String sku,
        @NotNull UUID sellerId,
        @NotBlank @Size(max = 255) String name,
        @Size(max = 2000) String description,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 10, fraction = 2) BigDecimal unitPrice,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
        Boolean active,
        @PositiveOrZero @Max(ProductService.MAX_QUANTITY) Integer initialQuantity,
        @PositiveOrZero @Max(ProductService.MAX_QUANTITY) Integer lowStockThreshold
) {
}
