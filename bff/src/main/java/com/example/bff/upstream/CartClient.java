package com.example.bff.upstream;

import com.example.bff.upstream.dto.CartSnapshotDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class CartClient {

    private final UpstreamHttpClient http;
    private final String token;

    public CartClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.cart.base-url:http://localhost:8088}") String baseUrl,
            @Value("${app.upstream.cart.token:local-dev-token}") String token
    ) {
        this.http = factory.create("cart-service", baseUrl);
        this.token = token;
    }

    public CartSnapshotDto getCart(UUID customerId) {
        UpstreamHttpClient.Response response = http.get(
                cartPath(customerId),
                Map.of(),
                authHeaders()
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    public CartSnapshotDto addItem(
            UUID customerId,
            UUID productId,
            int quantity,
            String currency
    ) {
        UpstreamHttpClient.Response response = http.post(
                cartPath(customerId) + "/items",
                Map.of(),
                authHeaders(),
                Map.of(
                        "productId", productId,
                        "quantity", quantity,
                        "currency", currency
                )
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    public CartSnapshotDto setItem(
            UUID customerId,
            UUID productId,
            int quantity,
            String currency
    ) {
        UpstreamHttpClient.Response response = http.put(
                cartPath(customerId) + "/items/" + productId,
                Map.of(),
                authHeaders(),
                Map.of(
                        "quantity", quantity,
                        "currency", currency
                )
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    public CartSnapshotDto removeItem(UUID customerId, UUID productId) {
        UpstreamHttpClient.Response response = http.delete(
                cartPath(customerId) + "/items/" + productId,
                Map.of(),
                authHeaders()
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    public CartSnapshotDto clearCart(UUID customerId) {
        UpstreamHttpClient.Response response = http.delete(
                cartPath(customerId),
                Map.of(),
                authHeaders()
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    public CartSnapshotDto mergeCart(
            UUID customerId,
            String currency,
            List<CartItemQuantity> items
    ) {
        List<Map<String, Object>> requestItems = items.stream()
                .map(item -> Map.<String, Object>of(
                        "productId", item.productId(),
                        "quantity", item.quantity()
                ))
                .toList();
        UpstreamHttpClient.Response response = http.post(
                cartPath(customerId) + "/merge",
                Map.of(),
                authHeaders(),
                Map.of(
                        "currency", currency,
                        "items", requestItems
                )
        );
        return http.read(http.requireBody(response), CartSnapshotDto.class);
    }

    private String cartPath(UUID customerId) {
        return "/v1/customers/" + customerId + "/cart";
    }

    private Map<String, String> authHeaders() {
        return Map.of("Authorization", "Bearer " + token);
    }

    public record CartItemQuantity(UUID productId, int quantity) {
    }
}
