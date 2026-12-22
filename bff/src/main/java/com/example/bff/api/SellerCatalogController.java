package com.example.bff.api;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.api.dto.MediaOrderRequest;
import com.example.bff.application.BffNotFoundException;
import com.example.bff.application.BffValidationException;
import com.example.bff.application.IdempotencyKeys;
import com.example.bff.application.MediaFacade;
import com.example.bff.upstream.ProductClient;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductPageDto;
import com.example.bff.upstream.dto.ProductStockDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.UUID;

@RestController
@RequestMapping("/api/seller/products")
@Validated
public class SellerCatalogController {

    private final ProductClient productClient;
    private final MediaFacade mediaFacade;

    public SellerCatalogController(ProductClient productClient, MediaFacade mediaFacade) {
        this.productClient = productClient;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public ProductPageDto list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return mediaFacade.enrich(productClient.list(active, sellerId(jwt), q, sort, direction, page, size));
    }

    @GetMapping("/{productId}")
    public ProductDto get(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return mediaFacade.enrich(requireOwnedProduct(sellerId(jwt), productId));
    }

    @PostMapping
    public ResponseEntity<ProductDto> create(
            @RequestBody JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        if (body == null || !body.isObject()) {
            throw new BffValidationException("Request body must be a JSON object");
        }
        ObjectNode payload = ((ObjectNode) body).deepCopy();
        payload.put("sellerId", sellerId.toString());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaFacade.enrich(productClient.create(payload)));
    }

    @PutMapping("/{productId}")
    public ProductDto update(
            @PathVariable UUID productId,
            @RequestBody JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        requireOwnedProduct(sellerId, productId);
        if (body == null || !body.isObject()) {
            throw new BffValidationException("Request body must be a JSON object");
        }
        return mediaFacade.enrich(productClient.update(productId, body));
    }

    @DeleteMapping("/{productId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        requireOwnedProduct(sellerId, productId);
        productClient.delete(productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{productId}/stock")
    public ProductStockDto getStock(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        requireOwnedProduct(sellerId, productId);
        return productClient.getStock(productId);
    }

    @PutMapping("/{productId}/stock")
    public ProductStockDto setStock(
            @PathVariable UUID productId,
            @RequestBody JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        requireOwnedProduct(sellerId, productId);
        return productClient.setStock(productId, body);
    }

    @PostMapping("/{productId}/stock/adjustments")
    public ProductStockDto adjustStock(
            @PathVariable UUID productId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody JsonNode body,
            @AuthenticationPrincipal Jwt jwt
    ) {
        UUID sellerId = sellerId(jwt);
        requireOwnedProduct(sellerId, productId);
        String key = IdempotencyKeys.require(idempotencyKey);
        return productClient.adjustStock(productId, key, body);
    }

    private ProductDto requireOwnedProduct(UUID sellerId, UUID productId) {
        ProductDto product = productClient.get(productId);
        if (product.sellerId() == null || !product.sellerId().equals(sellerId)) {
            throw new BffNotFoundException("product_not_found", "Product not found: " + productId);
        }
        return product;
    }

    private UUID sellerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
