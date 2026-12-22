package com.example.order.inventory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component("httpInventoryReservationClient")
public class HttpInventoryReservationClient implements InventoryReservationClient {

    private static final String RESERVATIONS_PATH = "/api/inventory/reservations";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final URI reservationsUri;
    private final Duration requestTimeout;

    public HttpInventoryReservationClient(
            JsonMapper jsonMapper,
            @Value("${app.inventory.base-url:http://localhost:8086}") String baseUrl,
            @Value("${app.inventory.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.inventory.request-timeout:4s}") Duration requestTimeout
    ) {
        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid inventory service HTTP timeouts");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Inventory service base URL must not be blank");
        }
        this.jsonMapper = jsonMapper;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        this.reservationsUri = URI.create(stripTrailingSlash(baseUrl) + RESERVATIONS_PATH);
    }

    @Override
    public void reserve(UUID orderId, List<InventoryItem> items) {
        String body;
        try {
            body = jsonMapper.writeValueAsString(new ReservationRequest(
                    orderId,
                    items.stream()
                            .map(item -> new ReservationItem(item.productId(), item.quantity()))
                            .toList()
            ));
        } catch (JacksonException exception) {
            throw new InventoryContractException(
                    "Could not serialize inventory reservation request",
                    exception
            );
        }

        HttpRequest request = HttpRequest.newBuilder(reservationsUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = send(request, "reserve inventory");
        handleReserveResponse(response.statusCode(), response.body(), orderId, items);
    }

    @Override
    public void release(UUID orderId) {
        HttpRequest request = HttpRequest.newBuilder(
                        URI.create(reservationsUri + "/" + orderId + "/release")
                )
                .timeout(requestTimeout)
                .header("Accept", "application/json")
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        HttpResponse<String> response = send(request, "release inventory reservation");
        int status = response.statusCode();
        if (status == 200 || status == 204 || status == 404) {
            return;
        }
        if (status == 408 || status == 425 || status == 429 || status >= 500) {
            throw new InventoryUnavailableException(errorMessage(status, response.body()));
        }
        throw new InventoryContractException(
                "Unexpected inventory release HTTP status " + status
        );
    }

    private HttpResponse<String> send(HttpRequest request, String operation) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new InventoryUnavailableException(
                    "Inventory request was interrupted: " + operation,
                    exception
            );
        } catch (IOException exception) {
            throw new InventoryUnavailableException(
                    "Inventory I/O error: " + exception.getMessage(),
                    exception
            );
        }
    }

    private void handleReserveResponse(
            int status,
            String body,
            UUID requestedOrderId,
            List<InventoryItem> requestedItems
    ) {
        if (status == 200 || status == 201) {
            parseReservation(body, requestedOrderId, requestedItems);
            return;
        }
        if (status == 408 || status == 425 || status == 429 || status >= 500) {
            throw new InventoryUnavailableException(errorMessage(status, body));
        }
        if (status == 409 || status == 404) {
            handleRejection(status, body);
        }
        if (status == 400) {
            throw new InventoryContractException(errorMessage(status, body));
        }
        throw new InventoryContractException(
                "Unexpected inventory reservation HTTP status " + status
        );
    }

    private void handleRejection(int status, String body) {
        JsonNode root = readObject(body, "inventory error response");
        String code = root.path("code").asString("");
        String detail = root.path("detail").asString("");
        if ("insufficient_stock".equals(code)) {
            throw new InsufficientStockException(parseShortages(root));
        }
        if ("product_not_available".equals(code) || "product_not_found".equals(code)) {
            throw new InventoryProductUnavailableException(
                    detail.isBlank() ? "Product is not available" : detail
            );
        }
        if ("reservation_conflict".equals(code) || "reservation_expired".equals(code)) {
            throw new InventoryReservationConflictException(
                    detail.isBlank() ? "Inventory reservation conflict" : detail
            );
        }
        throw new InventoryContractException(
                "Inventory service rejected reservation with HTTP " + status
                        + " [" + code + "]: " + detail
        );
    }

    private void parseReservation(
            String body,
            UUID requestedOrderId,
            List<InventoryItem> requestedItems
    ) {
        JsonNode root = readObject(body, "inventory reservation response");
        JsonNode orderIdNode = root.get("orderId");
        if (orderIdNode == null || !orderIdNode.isString()) {
            throw new InventoryContractException("Inventory response has no orderId");
        }
        UUID orderId;
        try {
            orderId = UUID.fromString(orderIdNode.asString());
        } catch (IllegalArgumentException exception) {
            throw new InventoryContractException("Inventory response has an invalid orderId", exception);
        }
        if (!requestedOrderId.equals(orderId)) {
            throw new InventoryContractException("Inventory response orderId does not match request");
        }

        JsonNode statusNode = root.get("status");
        if (statusNode == null || !statusNode.isString()) {
            throw new InventoryContractException("Inventory response has no status");
        }
        if (!"ACTIVE".equals(statusNode.asString())) {
            throw new InventoryReservationConflictException(
                    "Inventory reservation is " + statusNode.asString()
            );
        }

        JsonNode expiresAtNode = root.get("expiresAt");
        if (expiresAtNode == null || !expiresAtNode.isString()) {
            throw new InventoryContractException("Inventory response has no expiresAt");
        }
        try {
            Instant.parse(expiresAtNode.asString());
        } catch (RuntimeException exception) {
            throw new InventoryContractException("Inventory response has an invalid expiresAt", exception);
        }

        JsonNode itemsNode = root.get("items");
        if (itemsNode == null || !itemsNode.isArray()) {
            throw new InventoryContractException("Inventory response has no items array");
        }
        Map<UUID, Integer> expected = new HashMap<>();
        for (InventoryItem item : requestedItems) {
            expected.merge(item.productId(), item.quantity(), Integer::sum);
        }
        Set<UUID> seen = new HashSet<>();
        for (JsonNode item : itemsNode) {
            if (item == null || !item.isObject()) {
                throw new InventoryContractException("Inventory item must be an object");
            }
            JsonNode productIdNode = item.get("productId");
            if (productIdNode == null || !productIdNode.isString()) {
                throw new InventoryContractException("Inventory item has no productId");
            }
            UUID productId;
            try {
                productId = UUID.fromString(productIdNode.asString());
            } catch (IllegalArgumentException exception) {
                throw new InventoryContractException("Inventory item has an invalid productId", exception);
            }
            if (!expected.containsKey(productId) || !seen.add(productId)) {
                throw new InventoryContractException(
                        "Inventory response contains an unexpected product: " + productId
                );
            }
            JsonNode quantityNode = item.get("quantity");
            if (quantityNode == null || !quantityNode.isNumber()) {
                throw new InventoryContractException("Inventory item has no quantity");
            }
            if (quantityNode.asInt() != expected.get(productId)) {
                throw new InventoryContractException(
                        "Inventory response quantity does not match request for " + productId
                );
            }
        }
        if (seen.size() != expected.size()) {
            throw new InventoryContractException("Inventory response omits requested items");
        }
    }

    private List<InventoryShortage> parseShortages(JsonNode root) {
        JsonNode itemsNode = root.get("items");
        if (itemsNode == null || !itemsNode.isArray()) {
            throw new InventoryContractException("Insufficient stock response has no items array");
        }
        List<InventoryShortage> shortages = new ArrayList<>();
        for (JsonNode item : itemsNode) {
            if (item == null || !item.isObject()) {
                throw new InventoryContractException("Insufficient stock item must be an object");
            }
            JsonNode productIdNode = item.get("productId");
            JsonNode requestedNode = item.get("requested");
            JsonNode availableNode = item.get("available");
            if (productIdNode == null || !productIdNode.isString()
                    || requestedNode == null || !requestedNode.isNumber()
                    || availableNode == null || !availableNode.isNumber()) {
                throw new InventoryContractException("Invalid insufficient stock item");
            }
            try {
                shortages.add(new InventoryShortage(
                        UUID.fromString(productIdNode.asString()),
                        requestedNode.asInt(),
                        availableNode.asInt()
                ));
            } catch (IllegalArgumentException exception) {
                throw new InventoryContractException("Invalid productId in insufficiency", exception);
            }
        }
        if (shortages.isEmpty()) {
            throw new InventoryContractException("Insufficient stock response has no shortages");
        }
        return shortages;
    }

    private JsonNode readObject(String body, String description) {
        if (body == null || body.isBlank()) {
            throw new InventoryContractException(description + " is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new InventoryContractException(description + " must be a JSON object");
            }
            return root;
        } catch (JacksonException exception) {
            throw new InventoryContractException("Invalid " + description + " JSON", exception);
        }
    }

    private String errorMessage(int status, String body) {
        if (body == null || body.isBlank()) {
            return "Inventory service error HTTP " + status;
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root != null && root.isObject()) {
                String code = root.path("code").asString("");
                String detail = root.path("detail").asString("");
                if (!code.isBlank() || !detail.isBlank()) {
                    return "Inventory service error HTTP " + status
                            + " [" + code + "]: " + detail;
                }
            }
        } catch (JacksonException ignored) {
            // Fall back to a generic message below.
        }
        return "Inventory service error HTTP " + status;
    }

    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
    }

    private record ReservationRequest(UUID orderId, List<ReservationItem> items) {
    }

    private record ReservationItem(UUID productId, int quantity) {
    }
}
