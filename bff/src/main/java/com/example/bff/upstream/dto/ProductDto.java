package com.example.bff.upstream.dto;

import com.example.bff.api.dto.MediaImageDto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ProductDto(
        UUID id,
        String sku,
        UUID sellerId,
        String name,
        String description,
        BigDecimal unitPrice,
        String currency,
        boolean active,
        int availableQuantity,
        Integer lowStockThreshold,
        boolean lowStock,
        long stockVersion,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<MediaImageDto> images
) {
    public ProductDto(
            UUID id,
            String sku,
            UUID sellerId,
            String name,
            String description,
            BigDecimal unitPrice,
            String currency,
            boolean active,
            int availableQuantity,
            Integer lowStockThreshold,
            boolean lowStock,
            long stockVersion,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(
                id, sku, sellerId, name, description, unitPrice, currency, active,
                availableQuantity, lowStockThreshold, lowStock, stockVersion, version,
                createdAt, updatedAt, List.of()
        );
    }
}
