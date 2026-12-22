package com.example.bff.upstream;

import com.example.bff.upstream.dto.OrderDto;
import com.example.bff.upstream.dto.OrderPageDto;
import com.example.bff.upstream.dto.PaymentConflictDto;
import com.example.bff.upstream.dto.PaymentConflictPageDto;
import com.example.bff.upstream.dto.SellerOrderDetailDto;
import com.example.bff.upstream.dto.SellerOrderPageDto;
import com.example.bff.upstream.dto.SellerRevenueDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class OrderClient {

    public record CreateOrderResult(int status, OrderDto order) {
    }

    private final UpstreamHttpClient http;

    public OrderClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.order.base-url:http://localhost:8080}") String baseUrl
    ) {
        this.http = factory.create("order-service", baseUrl);
    }

    public CreateOrderResult create(Object body, String idempotencyKey) {
        UpstreamHttpClient.Response response = http.post(
                "/api/orders",
                Map.of(),
                Map.of("Idempotency-Key", idempotencyKey),
                body
        );
        String responseBody = http.requireBody(response);
        return new CreateOrderResult(response.status(), http.read(responseBody, OrderDto.class));
    }

    public OrderPageDto list(UUID customerId, String status, int page, int size) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        if (customerId != null) {
            query.put("customerId", customerId);
        }
        if (status != null) {
            query.put("status", status);
        }
        UpstreamHttpClient.Response response = http.get("/api/orders", query, Map.of());
        return http.read(http.requireBody(response), OrderPageDto.class);
    }

    public OrderDto get(UUID orderId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/orders/" + orderId,
                Map.of(),
                Map.of()
        );
        return http.read(http.requireBody(response), OrderDto.class);
    }

    public PaymentConflictPageDto listPaymentConflicts(
            boolean resolved,
            String reason,
            int page,
            int size
    ) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("resolved", resolved);
        query.put("page", page);
        query.put("size", size);
        if (reason != null && !reason.isBlank()) {
            query.put("reason", reason);
        }
        UpstreamHttpClient.Response response = http.get(
                "/api/admin/payment-conflicts",
                query,
                Map.of()
        );
        return http.read(http.requireBody(response), PaymentConflictPageDto.class);
    }

    public PaymentConflictDto resolvePaymentConflict(UUID conflictId, Object body) {
        UpstreamHttpClient.Response response = http.post(
                "/api/admin/payment-conflicts/" + conflictId + "/resolve",
                Map.of(),
                Map.of(),
                body
        );
        return http.read(http.requireBody(response), PaymentConflictDto.class);
    }

    public SellerOrderPageDto listSellerOrders(
            UUID sellerId,
            String status,
            int page,
            int size
    ) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("sellerId", sellerId);
        query.put("page", page);
        query.put("size", size);
        if (status != null) {
            query.put("status", status);
        }
        UpstreamHttpClient.Response response = http.get(
                "/api/seller/orders",
                query,
                Map.of()
        );
        return http.read(http.requireBody(response), SellerOrderPageDto.class);
    }

    public SellerOrderDetailDto getSellerOrder(UUID sellerId, UUID orderId) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("sellerId", sellerId);
        UpstreamHttpClient.Response response = http.get(
                "/api/seller/orders/" + orderId,
                query,
                Map.of()
        );
        return http.read(http.requireBody(response), SellerOrderDetailDto.class);
    }

    public SellerRevenueDto getSellerRevenue(UUID sellerId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/seller/revenue",
                Map.of("sellerId", sellerId),
                Map.of()
        );
        return http.read(http.requireBody(response), SellerRevenueDto.class);
    }
}
