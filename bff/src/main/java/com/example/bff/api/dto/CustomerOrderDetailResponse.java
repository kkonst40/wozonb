package com.example.bff.api.dto;

import com.example.bff.upstream.dto.OrderDto;

import java.util.List;

public record CustomerOrderDetailResponse(
        OrderDto order,
        CustomerPaymentResponse payment,
        List<CustomerNotificationResponse> notifications
) {
}
