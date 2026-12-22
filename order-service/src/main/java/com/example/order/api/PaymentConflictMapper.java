package com.example.order.api;

import com.example.order.api.dto.PaymentConflictPageResponse;
import com.example.order.api.dto.PaymentConflictResponse;
import com.example.order.application.PaymentConflictPageResult;
import com.example.order.application.PaymentConflictResult;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PaymentConflictMapper {

    public PaymentConflictPageResponse toResponse(PaymentConflictPageResult result) {
        List<PaymentConflictResponse> items = result.items().stream()
                .map(this::toResponse)
                .toList();
        return new PaymentConflictPageResponse(
                items,
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    public PaymentConflictResponse toResponse(PaymentConflictResult result) {
        return new PaymentConflictResponse(
                result.id(),
                result.eventId(),
                result.orderId(),
                result.paymentId(),
                result.reason(),
                result.currentOrderStatus(),
                result.incomingStatus(),
                result.eventType(),
                result.amount(),
                result.currency(),
                result.detectedAt(),
                result.resolvedAt(),
                result.resolution(),
                result.resolvedBy(),
                result.notes()
        );
    }
}
