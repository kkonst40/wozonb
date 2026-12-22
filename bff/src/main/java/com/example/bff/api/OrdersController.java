package com.example.bff.api;

import com.example.bff.api.dto.CreateOrderRequest;
import com.example.bff.api.dto.CustomerOrderDetailResponse;
import com.example.bff.application.OrderFacade;
import com.example.bff.upstream.OrderClient;
import com.example.bff.upstream.dto.OrderDto;
import com.example.bff.upstream.dto.OrderPageDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@Validated
public class OrdersController {

    private final OrderFacade orderFacade;

    public OrdersController(OrderFacade orderFacade) {
        this.orderFacade = orderFacade;
    }

    @PostMapping
    public ResponseEntity<OrderDto> create(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @AuthenticationPrincipal Jwt jwt
    ) {
        OrderClient.CreateOrderResult result = orderFacade.createOrder(
                customerId(jwt),
                request,
                idempotencyKey
        );
        return ResponseEntity.status(result.status()).body(result.order());
    }

    @GetMapping
    public OrderPageDto list(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return orderFacade.listCustomerOrders(customerId(jwt), status, page, size);
    }

    @GetMapping("/{orderId}")
    public CustomerOrderDetailResponse get(
            @PathVariable UUID orderId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return orderFacade.getCustomerOrder(customerId(jwt), orderId);
    }

    private UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
