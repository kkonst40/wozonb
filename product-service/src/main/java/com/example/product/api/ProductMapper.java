package com.example.product.api;

import com.example.product.api.dto.AdjustStockRequest;
import com.example.product.api.dto.CreateProductRequest;
import com.example.product.api.dto.CreateReservationRequest;
import com.example.product.api.dto.ProductPageResponse;
import com.example.product.api.dto.ProductResponse;
import com.example.product.api.dto.ProductStockResponse;
import com.example.product.api.dto.ReservationResponse;
import com.example.product.api.dto.SetStockRequest;
import com.example.product.api.dto.UpdateProductRequest;
import com.example.product.application.AdjustStockCommand;
import com.example.product.application.CreateProductCommand;
import com.example.product.application.ProductPageResult;
import com.example.product.application.ProductResult;
import com.example.product.application.ReservationResult;
import com.example.product.application.ReserveStockCommand;
import com.example.product.application.SetStockCommand;
import com.example.product.application.StockResult;
import com.example.product.application.UpdateProductCommand;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ProductMapper {

    public CreateProductCommand toCommand(CreateProductRequest request) {
        return new CreateProductCommand(
                request.sku(),
                request.sellerId(),
                request.name(),
                request.description(),
                request.unitPrice(),
                request.currency(),
                request.active() == null || request.active(),
                request.initialQuantity(),
                request.lowStockThreshold()
        );
    }

    public UpdateProductCommand toCommand(UpdateProductRequest request) {
        return new UpdateProductCommand(
                request.name(),
                request.description(),
                request.unitPrice(),
                request.currency(),
                request.active(),
                request.lowStockThreshold(),
                request.version()
        );
    }

    public SetStockCommand toCommand(SetStockRequest request) {
        return new SetStockCommand(
                request.onHand(),
                request.reason(),
                request.stockVersion()
        );
    }

    public AdjustStockCommand toCommand(AdjustStockRequest request) {
        return new AdjustStockCommand(
                request.delta(),
                request.type(),
                request.reason()
        );
    }

    public ReserveStockCommand toCommand(CreateReservationRequest request) {
        return new ReserveStockCommand(
                request.orderId(),
                request.items().stream()
                        .map(item -> new ReserveStockCommand.ReserveStockItemCommand(
                                item.productId(),
                                item.quantity()
                        ))
                        .toList()
        );
    }

    public ProductResponse toResponse(ProductResult result) {
        return new ProductResponse(
                result.id(),
                result.sku(),
                result.sellerId(),
                result.name(),
                result.description(),
                result.unitPrice(),
                result.currency(),
                result.active(),
                result.availableQuantity(),
                result.lowStockThreshold(),
                result.lowStock(),
                result.stockVersion(),
                result.version(),
                result.createdAt(),
                result.updatedAt()
        );
    }

    public ProductPageResponse toResponse(ProductPageResult result) {
        List<ProductResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new ProductPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    public ProductStockResponse toResponse(StockResult result) {
        return new ProductStockResponse(
                result.productId(),
                result.onHand(),
                result.reserved(),
                result.available(),
                result.lowStockThreshold(),
                result.lowStock(),
                result.stockVersion(),
                result.updatedAt()
        );
    }

    public ReservationResponse toResponse(ReservationResult result) {
        return new ReservationResponse(
                result.orderId(),
                result.status().name(),
                result.items().stream()
                        .map(item -> new ReservationResponse.ReservationItemResponse(
                                item.productId(),
                                item.quantity()
                        ))
                        .toList(),
                result.expiresAt(),
                result.confirmedLate(),
                result.createdAt(),
                result.updatedAt()
        );
    }
}
