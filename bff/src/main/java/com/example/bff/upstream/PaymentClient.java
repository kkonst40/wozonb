package com.example.bff.upstream;

import com.example.bff.upstream.dto.ManualReconciliationQueueItemDto;
import com.example.bff.upstream.dto.ManualReconciliationResultDto;
import com.example.bff.upstream.dto.PaymentDto;
import com.example.bff.upstream.dto.PaymentMethodDto;
import com.example.bff.upstream.dto.PaymentPageDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class PaymentClient {

    private final UpstreamHttpClient http;
    private final String adminToken;

    public PaymentClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.payment.base-url:http://localhost:8081}") String baseUrl,
            @Value("${app.upstream.payment.admin-token:local-dev-token}") String adminToken
    ) {
        this.http = factory.create("payment-service", baseUrl);
        this.adminToken = adminToken;
    }

    public List<PaymentMethodDto> listMethods(UUID customerId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/payment-methods",
                Map.of("customerId", customerId),
                Map.of()
        );
        String body = http.requireBody(response);
        return Arrays.asList(http.read(body, PaymentMethodDto[].class));
    }

    public PaymentMethodDto getMethod(UUID paymentMethodId, UUID customerId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/payment-methods/" + paymentMethodId,
                Map.of("customerId", customerId),
                Map.of()
        );
        return http.read(http.requireBody(response), PaymentMethodDto.class);
    }

    public PaymentMethodDto bind(Object body, String idempotencyKey) {
        UpstreamHttpClient.Response response = http.post(
                "/api/payment-methods",
                Map.of(),
                Map.of("Idempotency-Key", idempotencyKey),
                body
        );
        return http.read(http.requireBody(response), PaymentMethodDto.class);
    }

    public PaymentMethodDto setDefault(UUID paymentMethodId, UUID customerId) {
        UpstreamHttpClient.Response response = http.post(
                "/api/payment-methods/" + paymentMethodId + "/default",
                Map.of("customerId", customerId),
                Map.of(),
                null
        );
        return http.read(http.requireBody(response), PaymentMethodDto.class);
    }

    public void revoke(UUID paymentMethodId, UUID customerId) {
        UpstreamHttpClient.Response response = http.delete(
                "/api/payment-methods/" + paymentMethodId,
                Map.of("customerId", customerId),
                Map.of()
        );
        http.requireBody(response);
    }

    public PaymentDto getPaymentByOrderId(UUID orderId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/payments/by-order/" + orderId,
                Map.of(),
                Map.of()
        );
        return http.read(http.requireBody(response), PaymentDto.class);
    }

    public PaymentPageDto listPayments(UUID customerId, String status, int page, int size) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        if (customerId != null) {
            query.put("customerId", customerId);
        }
        if (status != null) {
            query.put("status", status);
        }
        UpstreamHttpClient.Response response = http.get("/api/payments", query, Map.of());
        return http.read(http.requireBody(response), PaymentPageDto.class);
    }

    public List<ManualReconciliationQueueItemDto> manualQueue(int limit) {
        UpstreamHttpClient.Response response = http.get(
                "/api/admin/payments/manual-reconciliation",
                Map.of("limit", limit),
                adminHeaders()
        );
        String body = http.requireBody(response);
        return Arrays.asList(http.read(body, ManualReconciliationQueueItemDto[].class));
    }

    public ManualReconciliationResultDto manualReconcile(UUID paymentId, Object body) {
        UpstreamHttpClient.Response response = http.post(
                "/api/admin/payments/" + paymentId + "/manual-reconciliation",
                Map.of(),
                adminHeaders(),
                body
        );
        return http.read(http.requireBody(response), ManualReconciliationResultDto.class);
    }

    private Map<String, String> adminHeaders() {
        return Map.of("Authorization", "Bearer " + adminToken);
    }
}
