package com.example.order.api;

import com.example.order.api.dto.SellerOrderDetailResponse;
import com.example.order.api.dto.SellerOrderItemResponse;
import com.example.order.api.dto.SellerOrderPageResponse;
import com.example.order.api.dto.SellerOrderSummaryResponse;
import com.example.order.api.dto.SellerRevenueCurrencyResponse;
import com.example.order.api.dto.SellerRevenueResponse;
import com.example.order.application.SellerOrderDetailResult;
import com.example.order.application.SellerOrderItemResult;
import com.example.order.application.SellerOrderPageResult;
import com.example.order.application.SellerOrderSummaryResult;
import com.example.order.application.SellerRevenueCurrencyResult;
import com.example.order.application.SellerRevenueResult;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class SellerOrderMapper {

    public SellerOrderPageResponse toResponse(SellerOrderPageResult result) {
        List<SellerOrderSummaryResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new SellerOrderPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    public SellerOrderDetailResponse toResponse(SellerOrderDetailResult result) {
        List<SellerOrderItemResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new SellerOrderDetailResponse(
                result.orderId(),
                result.status(),
                result.currency(),
                result.createdAt(),
                result.cancellationReason(),
                result.itemCount(),
                result.totalQuantity(),
                result.sellerTotalAmount(),
                items
        );
    }

    public SellerRevenueResponse toResponse(SellerRevenueResult result) {
        List<SellerRevenueCurrencyResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new SellerRevenueResponse(items);
    }

    private SellerOrderSummaryResponse toResponse(SellerOrderSummaryResult result) {
        return new SellerOrderSummaryResponse(
                result.orderId(),
                result.status(),
                result.currency(),
                result.createdAt(),
                result.cancellationReason(),
                result.itemCount(),
                result.totalQuantity(),
                result.sellerTotalAmount()
        );
    }

    private SellerOrderItemResponse toResponse(SellerOrderItemResult result) {
        return new SellerOrderItemResponse(
                result.lineNumber(),
                result.productId(),
                result.productName(),
                result.quantity(),
                result.unitPrice(),
                result.lineTotal()
        );
    }

    private SellerRevenueCurrencyResponse toResponse(SellerRevenueCurrencyResult result) {
        return new SellerRevenueCurrencyResponse(
                result.currency(),
                result.confirmedRevenue(),
                result.confirmedOrders(),
                result.pendingAmount(),
                result.pendingOrders(),
                result.cancelledOrders()
        );
    }
}
