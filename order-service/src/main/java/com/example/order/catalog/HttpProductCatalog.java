package com.example.order.catalog;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

@Component("httpProductCatalog")
public class HttpProductCatalog implements ProductCatalog {

    private static final String LOOKUP_PATH = "/api/products/lookup";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final int BATCH_SIZE = 100;
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    private final JsonMapper jsonMapper;
    private final HttpClient httpClient;
    private final URI lookupUri;
    private final Duration requestTimeout;

    public HttpProductCatalog(
            JsonMapper jsonMapper,
            @Value("${app.catalog.base-url:http://localhost:8086}") String baseUrl,
            @Value("${app.catalog.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.catalog.request-timeout:4s}") Duration requestTimeout
    ) {
        if (connectTimeout.isNegative() || connectTimeout.isZero()
                || requestTimeout.isNegative() || requestTimeout.isZero()) {
            throw new IllegalArgumentException("Invalid product service HTTP timeouts");
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("Product service base URL must not be blank");
        }
        this.jsonMapper = jsonMapper;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();
        this.lookupUri = URI.create(stripTrailingSlash(baseUrl) + LOOKUP_PATH);
    }

    @Override
    public List<CatalogProduct> findByIds(Collection<UUID> productIds) {
        Objects.requireNonNull(productIds, "productIds must not be null");
        Set<UUID> uniqueIds = new LinkedHashSet<>(productIds);
        if (uniqueIds.isEmpty()) {
            return List.of();
        }
        List<CatalogProduct> products = new ArrayList<>();
        for (List<UUID> batch : partition(uniqueIds)) {
            products.addAll(lookupBatch(batch));
        }
        return products;
    }

    private List<CatalogProduct> lookupBatch(List<UUID> productIds) {
        String body;
        try {
            body = jsonMapper.writeValueAsString(new LookupRequest(productIds));
        } catch (JacksonException exception) {
            throw new ProductCatalogContractException(
                    "Could not serialize product lookup request",
                    exception
            );
        }
        HttpRequest request = HttpRequest.newBuilder(lookupUri)
                .timeout(requestTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header(REQUEST_ID_HEADER, UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ProductCatalogUnavailableException(
                    "Product service request was interrupted",
                    exception
            );
        } catch (IOException exception) {
            throw new ProductCatalogUnavailableException(
                    "Product service I/O error: " + exception.getMessage(),
                    exception
            );
        }

        return toProducts(response.statusCode(), response.body(), new HashSet<>(productIds));
    }

    private List<CatalogProduct> toProducts(int httpStatus, String body, Set<UUID> requestedIds) {
        if (httpStatus == 200) {
            return parseProducts(body, requestedIds);
        }
        if (httpStatus == 408 || httpStatus == 425 || httpStatus == 429 || httpStatus >= 500) {
            throw new ProductCatalogUnavailableException(errorMessage(httpStatus, body));
        }
        throw new ProductCatalogContractException(
                "Unexpected product service HTTP status " + httpStatus
        );
    }

    private List<CatalogProduct> parseProducts(String body, Set<UUID> requestedIds) {
        if (body == null || body.isBlank()) {
            throw new ProductCatalogContractException("Product service response body is empty");
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root == null || !root.isObject()) {
                throw new ProductCatalogContractException(
                        "Product service response must be a JSON object"
                );
            }
            JsonNode items = root.get("items");
            if (items == null || !items.isArray()) {
                throw new ProductCatalogContractException(
                        "Product service response has no items array"
                );
            }
            List<CatalogProduct> products = new ArrayList<>();
            Set<UUID> seen = new HashSet<>();
            for (JsonNode item : items) {
                products.add(parseProduct(item, requestedIds, seen));
            }
            return products;
        } catch (JacksonException exception) {
            throw new ProductCatalogContractException(
                    "Invalid product service response JSON",
                    exception
            );
        }
    }

    private CatalogProduct parseProduct(JsonNode item, Set<UUID> requestedIds, Set<UUID> seen) {
        if (item == null || !item.isObject()) {
            throw new ProductCatalogContractException("Product service item must be a JSON object");
        }
        JsonNode idNode = item.get("id");
        if (idNode == null || !idNode.isString()) {
            throw new ProductCatalogContractException(
                    "Product service item has no textual id"
            );
        }
        UUID id;
        try {
            id = UUID.fromString(idNode.asString());
        } catch (IllegalArgumentException exception) {
            throw new ProductCatalogContractException(
                    "Product service item contains an invalid id",
                    exception
            );
        }
        if (!requestedIds.contains(id)) {
            throw new ProductCatalogContractException(
                    "Product service returned an unexpected product id: " + id
            );
        }
        if (!seen.add(id)) {
            throw new ProductCatalogContractException(
                    "Product service returned duplicate product id: " + id
            );
        }

        JsonNode nameNode = item.get("name");
        if (nameNode == null || !nameNode.isString() || nameNode.asString().isBlank()) {
            throw new ProductCatalogContractException(
                    "Product service item has no textual name"
            );
        }
        JsonNode priceNode = item.get("unitPrice");
        if (priceNode == null || !priceNode.isNumber()) {
            throw new ProductCatalogContractException(
                    "Product service item has no numeric unitPrice"
            );
        }
        BigDecimal unitPrice = priceNode.decimalValue();
        if (unitPrice.signum() <= 0 || unitPrice.scale() > 2) {
            throw new ProductCatalogContractException(
                    "Product service item has an invalid unitPrice"
            );
        }
        JsonNode currencyNode = item.get("currency");
        if (currencyNode == null || !currencyNode.isString()
                || !CURRENCY_PATTERN.matcher(currencyNode.asString()).matches()) {
            throw new ProductCatalogContractException(
                    "Product service item has an invalid currency"
            );
        }
        JsonNode activeNode = item.get("active");
        if (activeNode == null || !activeNode.isBoolean()) {
            throw new ProductCatalogContractException(
                    "Product service item has no boolean active flag"
            );
        }
        JsonNode sellerIdNode = item.get("sellerId");
        if (sellerIdNode == null || !sellerIdNode.isString()) {
            throw new ProductCatalogContractException(
                    "Product service item has no textual sellerId"
            );
        }
        UUID sellerId;
        try {
            sellerId = UUID.fromString(sellerIdNode.asString());
        } catch (IllegalArgumentException exception) {
            throw new ProductCatalogContractException(
                    "Product service item contains an invalid sellerId",
                    exception
            );
        }

        return new CatalogProduct(
                id,
                nameNode.asString(),
                unitPrice,
                currencyNode.asString(),
                activeNode.asBoolean(),
                sellerId
        );
    }

    private String errorMessage(int httpStatus, String body) {
        if (body == null || body.isBlank()) {
            return "Product service error HTTP " + httpStatus;
        }
        try {
            JsonNode root = jsonMapper.readTree(body);
            if (root != null && root.isObject()) {
                String code = root.path("code").asString("");
                String detail = root.path("detail").asString("");
                if (!code.isBlank() || !detail.isBlank()) {
                    return "Product service error HTTP " + httpStatus
                            + " [" + code + "]: " + detail;
                }
            }
        } catch (JacksonException ignored) {
            // Fall back to a generic message below.
        }
        return "Product service error HTTP " + httpStatus;
    }

    private List<List<UUID>> partition(Set<UUID> productIds) {
        List<UUID> all = new ArrayList<>(productIds);
        List<List<UUID>> batches = new ArrayList<>();
        for (int start = 0; start < all.size(); start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, all.size());
            batches.add(all.subList(start, end));
        }
        return batches;
    }

    private static String stripTrailingSlash(String baseUrl) {
        return baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
    }

    private record LookupRequest(List<UUID> productIds) {
    }
}
