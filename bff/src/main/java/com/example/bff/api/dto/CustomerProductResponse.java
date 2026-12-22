package com.example.bff.api.dto;

import com.example.bff.api.dto.MediaImageDto;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record CustomerProductResponse(
        UUID id,
        String sku,
        UUID sellerId,
        String name,
        String description,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        int availableQuantity,
        boolean lowStock,
        List<MediaImageDto> images
) {
    public CustomerProductResponse(
            UUID id,
            String sku,
            UUID sellerId,
            String name,
            String description,
            BigDecimal unitPrice,
            String currency,
            boolean active,
            int availableQuantity,
            boolean lowStock
    ) {
        this(
                id, sku, sellerId, name, description, unitPrice, currency, active,
                availableQuantity, lowStock, List.of()
        );
    }
}
