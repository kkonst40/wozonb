package com.example.order.api;

import com.example.order.api.dto.SellerOrderDetailResponse;
import com.example.order.api.dto.SellerOrderPageResponse;
import com.example.order.api.dto.SellerRevenueResponse;
import com.example.order.application.SellerOrderService;
import com.example.order.domain.OrderStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
public class SellerOrderController {

    private final SellerOrderService sellerOrderService;
    private final SellerOrderMapper sellerOrderMapper;

    public SellerOrderController(
            SellerOrderService sellerOrderService,
            SellerOrderMapper sellerOrderMapper
    ) {
        this.sellerOrderService = sellerOrderService;
        this.sellerOrderMapper = sellerOrderMapper;
    }

    @GetMapping("/orders")
    public SellerOrderPageResponse listOrders(
            @RequestParam UUID sellerId,
            @RequestParam(required = false) OrderStatus status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return sellerOrderMapper.toResponse(
                sellerOrderService.listOrders(sellerId, status, page, size)
        );
    }

    @GetMapping("/orders/{orderId}")
    public SellerOrderDetailResponse getOrder(
            @RequestParam UUID sellerId,
            @PathVariable UUID orderId
    ) {
        return sellerOrderMapper.toResponse(sellerOrderService.getOrder(sellerId, orderId));
    }

    @GetMapping("/revenue")
    public SellerRevenueResponse getRevenue(@RequestParam UUID sellerId) {
        return sellerOrderMapper.toResponse(sellerOrderService.getRevenue(sellerId));
    }
}
