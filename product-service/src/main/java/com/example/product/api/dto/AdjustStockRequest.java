package com.example.product.api.dto;

import com.example.product.application.ProductService;
import com.example.product.domain.StockAdjustmentType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AdjustStockRequest(
        @NotNull @Min(-ProductService.MAX_QUANTITY) @Max(ProductService.MAX_QUANTITY) Integer delta,
        @NotNull StockAdjustmentType type,
        @NotBlank @Size(max = 500) String reason
) {
}
