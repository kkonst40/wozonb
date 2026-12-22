package com.example.bff.api;

import com.example.bff.api.dto.OrderDetailResponse;
import com.example.bff.application.OrderFacade;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.dto.OrderPageDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/orders")
@Validated
public class AdminOrdersController {

    private final OrderFacade orderFacade;
    private final SessionService sessionService;

    public AdminOrdersController(OrderFacade orderFacade, SessionService sessionService) {
        this.orderFacade = orderFacade;
        this.sessionService = sessionService;
    }

    @GetMapping
    public OrderPageDto list(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return orderFacade.listAdminOrders(customerId, status, page, size);
    }

    @GetMapping("/{orderId}")
    public OrderDetailResponse get(
            @PathVariable UUID orderId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return orderFacade.getAdminOrder(orderId);
    }
}
