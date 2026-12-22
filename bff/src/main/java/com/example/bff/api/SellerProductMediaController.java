package com.example.bff.api;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.api.dto.MediaOrderRequest;
import com.example.bff.application.BffNotFoundException;
import com.example.bff.application.BffValidationException;
import com.example.bff.application.MediaFacade;
import com.example.bff.upstream.ProductClient;
import com.example.bff.upstream.dto.ProductDto;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/seller/products/{productId}/images")
public class SellerProductMediaController {

    private final ProductClient productClient;
    private final MediaFacade mediaFacade;

    public SellerProductMediaController(ProductClient productClient, MediaFacade mediaFacade) {
        this.productClient = productClient;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public List<MediaImageDto> list(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        requireOwnedProduct(sellerId(jwt), productId);
        return mediaFacade.listForEntity(MediaFacade.ENTITY_PRODUCT, productId);
    }

    @PostMapping
    public ResponseEntity<MediaImageDto> upload(
            @PathVariable UUID productId,
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt
    ) {
        requireOwnedProduct(sellerId(jwt), productId);
        MediaImageDto image = mediaFacade.upload(MediaFacade.ENTITY_PRODUCT, productId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(image);
    }

    @PutMapping("/order")
    public List<MediaImageDto> reorder(
            @PathVariable UUID productId,
            @RequestBody MediaOrderRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        requireOwnedProduct(sellerId(jwt), productId);
        if (request == null || request.mediaIds() == null) {
            throw new BffValidationException("mediaIds is required");
        }
        return mediaFacade.reorder(MediaFacade.ENTITY_PRODUCT, productId, request.mediaIds());
    }

    @DeleteMapping("/{mediaId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID productId,
            @PathVariable UUID mediaId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        requireOwnedProduct(sellerId(jwt), productId);
        mediaFacade.delete(mediaId, MediaFacade.ENTITY_PRODUCT, productId);
        return ResponseEntity.noContent().build();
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
