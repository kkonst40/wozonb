package com.example.bff.api;

import com.example.bff.upstream.OrderClient;
import com.example.bff.upstream.dto.SellerOrderDetailDto;
import com.example.bff.upstream.dto.SellerOrderPageDto;
import com.example.bff.upstream.dto.SellerRevenueDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/seller")
@Validated
public class SellerOrdersController {

    private final OrderClient orderClient;

    public SellerOrdersController(OrderClient orderClient) {
        this.orderClient = orderClient;
    }

    @GetMapping("/orders")
    public SellerOrderPageDto listOrders(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return orderClient.listSellerOrders(sellerId(jwt), status, page, size);
    }

    @GetMapping("/orders/{orderId}")
    public SellerOrderDetailDto getOrder(
            @PathVariable UUID orderId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return orderClient.getSellerOrder(sellerId(jwt), orderId);
    }

    @GetMapping("/revenue")
    public SellerRevenueDto getRevenue(@AuthenticationPrincipal Jwt jwt) {
        return orderClient.getSellerRevenue(sellerId(jwt));
    }

    private UUID sellerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
