package com.example.bff.upstream;

import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductLookupDto;
import com.example.bff.upstream.dto.ProductPageDto;
import com.example.bff.upstream.dto.ProductStockDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
public class ProductClient {

    private final UpstreamHttpClient http;

    public ProductClient(
            UpstreamHttpClientFactory factory,
            @Value("${app.upstream.product.base-url:http://localhost:8086}") String baseUrl
    ) {
        this.http = factory.create("product-service", baseUrl);
    }

    public ProductPageDto list(
            Boolean active,
            UUID sellerId,
            String q,
            String sort,
            String direction,
            int page,
            int size
    ) {
        Map<String, Object> query = new LinkedHashMap<>();
        query.put("page", page);
        query.put("size", size);
        if (active != null) {
            query.put("active", active);
        }
        if (sellerId != null) {
            query.put("sellerId", sellerId);
        }
        if (q != null) {
            query.put("q", q);
        }
        if (sort != null) {
            query.put("sort", sort);
        }
        if (direction != null) {
            query.put("direction", direction);
        }
        UpstreamHttpClient.Response response = http.get("/api/products", query, Map.of());
        return http.read(http.requireBody(response), ProductPageDto.class);
    }

    public ProductDto get(UUID productId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/products/" + productId,
                Map.of(),
                Map.of()
        );
        return http.read(http.requireBody(response), ProductDto.class);
    }

    public ProductLookupDto lookup(List<UUID> productIds) {
        UpstreamHttpClient.Response response = http.post(
                "/api/products/lookup",
                Map.of(),
                Map.of(),
                Map.of("productIds", productIds)
        );
        return http.read(http.requireBody(response), ProductLookupDto.class);
    }

    public ProductDto create(JsonNode body) {
        UpstreamHttpClient.Response response = http.post(
                "/api/products",
                Map.of(),
                Map.of(),
                body
        );
        return http.read(http.requireBody(response), ProductDto.class);
    }

    public ProductDto update(UUID productId, JsonNode body) {
        UpstreamHttpClient.Response response = http.put(
                "/api/products/" + productId,
                Map.of(),
                Map.of(),
                body
        );
        return http.read(http.requireBody(response), ProductDto.class);
    }

    public void delete(UUID productId) {
        UpstreamHttpClient.Response response = http.delete(
                "/api/products/" + productId,
                Map.of(),
                Map.of()
        );
        http.requireBody(response);
    }

    public ProductStockDto getStock(UUID productId) {
        UpstreamHttpClient.Response response = http.get(
                "/api/products/" + productId + "/stock",
                Map.of(),
                Map.of()
        );
        return http.read(http.requireBody(response), ProductStockDto.class);
    }

    public ProductStockDto setStock(UUID productId, JsonNode body) {
        UpstreamHttpClient.Response response = http.put(
                "/api/products/" + productId + "/stock",
                Map.of(),
                Map.of(),
                body
        );
        return http.read(http.requireBody(response), ProductStockDto.class);
    }

    public ProductStockDto adjustStock(UUID productId, String idempotencyKey, JsonNode body) {
        UpstreamHttpClient.Response response = http.post(
                "/api/products/" + productId + "/stock/adjustments",
                Map.of(),
                Map.of("Idempotency-Key", idempotencyKey),
                body
        );
        return http.read(http.requireBody(response), ProductStockDto.class);
    }
}
