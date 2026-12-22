package com.example.bff.api.dto;

import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.OrderDto;
import com.example.bff.upstream.dto.PaymentDto;

import java.util.List;

public record OrderDetailResponse(
        OrderDto order,
        PaymentDto payment,
        List<NotificationDto> notifications
) {
}
