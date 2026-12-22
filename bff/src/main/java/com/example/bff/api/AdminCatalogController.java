package com.example.bff.api;

import com.example.bff.application.IdempotencyKeys;
import com.example.bff.application.MediaFacade;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.ProductClient;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductPageDto;
import com.example.bff.upstream.dto.ProductStockDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/products")
@Validated
public class AdminCatalogController {

    private final ProductClient productClient;
    private final SessionService sessionService;
    private final MediaFacade mediaFacade;

    public AdminCatalogController(
            ProductClient productClient,
            SessionService sessionService,
            MediaFacade mediaFacade
    ) {
        this.productClient = productClient;
        this.sessionService = sessionService;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public ProductPageDto list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID sellerId,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(productClient.list(active, sellerId, q, sort, direction, page, size));
    }

    @GetMapping("/{productId}")
    public ProductDto get(
            @PathVariable UUID productId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(productClient.get(productId));
    }

    @PostMapping
    public ResponseEntity<ProductDto> create(
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaFacade.enrich(productClient.create(body)));
    }

    @PutMapping("/{productId}")
    public ProductDto update(
            @PathVariable UUID productId,
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(productClient.update(productId, body));
    }

    @DeleteMapping("/{productId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID productId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        productClient.delete(productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{productId}/stock")
    public ProductStockDto getStock(
            @PathVariable UUID productId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return productClient.getStock(productId);
    }

    @PutMapping("/{productId}/stock")
    public ProductStockDto setStock(
            @PathVariable UUID productId,
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return productClient.setStock(productId, body);
    }

    @PostMapping("/{productId}/stock/adjustments")
    public ProductStockDto adjustStock(
            @PathVariable UUID productId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        String key = IdempotencyKeys.require(idempotencyKey);
        return productClient.adjustStock(productId, key, body);
    }
}
