package com.example.order.api;

import com.example.order.api.dto.CreateOrderItemRequest;
import com.example.order.api.dto.CreateOrderRequest;
import com.example.order.api.dto.OrderItemResponse;
import com.example.order.api.dto.OrderPageResponse;
import com.example.order.api.dto.OrderResponse;
import com.example.order.api.dto.OrderSummaryResponse;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderItemResult;
import com.example.order.application.OrderPageResult;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderSummaryResult;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class OrderMapper {

    public CreateOrderCommand toCommand(CreateOrderRequest request) {
        List<CreateOrderItemCommand> items = request.items().stream()
                .map(this::toCommand)
                .toList();
        return new CreateOrderCommand(
                request.customerId(),
                request.paymentMethodId(),
                request.currency(),
                items
        );
    }

    public OrderResponse toResponse(OrderResult result) {
        List<OrderItemResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new OrderResponse(
                result.id(),
                result.customerId(),
                result.paymentMethodId(),
                result.status(),
                result.currency(),
                result.totalAmount(),
                result.createdAt(),
                result.cancellationReason(),
                items
        );
    }

    public OrderPageResponse toResponse(OrderPageResult result) {
        List<OrderSummaryResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new OrderPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    private OrderSummaryResponse toResponse(OrderSummaryResult result) {
        return new OrderSummaryResponse(
                result.id(),
                result.customerId(),
                result.paymentMethodId(),
                result.status(),
                result.currency(),
                result.totalAmount(),
                result.createdAt(),
                result.cancellationReason()
        );
    }

    private CreateOrderItemCommand toCommand(CreateOrderItemRequest item) {
        return new CreateOrderItemCommand(
                item.productId(),
                item.quantity()
        );
    }

    private OrderItemResponse toResponse(OrderItemResult item) {
        return new OrderItemResponse(
                item.lineNumber(),
                item.productId(),
                item.productName(),
                item.quantity(),
                item.unitPrice()
        );
    }
}
