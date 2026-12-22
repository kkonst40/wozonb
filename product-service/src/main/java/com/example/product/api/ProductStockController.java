package com.example.product.api;

import com.example.product.api.dto.AdjustStockRequest;
import com.example.product.api.dto.ProductStockResponse;
import com.example.product.api.dto.SetStockRequest;
import com.example.product.application.StockAdminService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/products/{productId}/stock")
public class ProductStockController {

    private final StockAdminService stockAdminService;
    private final ProductMapper productMapper;

    public ProductStockController(StockAdminService stockAdminService, ProductMapper productMapper) {
        this.stockAdminService = stockAdminService;
        this.productMapper = productMapper;
    }

    @GetMapping
    public ProductStockResponse get(@PathVariable UUID productId) {
        return productMapper.toResponse(stockAdminService.get(productId));
    }

    @PutMapping
    public ProductStockResponse set(
            @PathVariable UUID productId,
            @Valid @RequestBody SetStockRequest request
    ) {
        return productMapper.toResponse(
                stockAdminService.set(productId, productMapper.toCommand(request))
        );
    }

    @PostMapping("/adjustments")
    public ProductStockResponse adjust(
            @PathVariable UUID productId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody AdjustStockRequest request
    ) {
        return productMapper.toResponse(
                stockAdminService.adjust(
                        productId,
                        idempotencyKey,
                        productMapper.toCommand(request)
                )
        );
    }
}
