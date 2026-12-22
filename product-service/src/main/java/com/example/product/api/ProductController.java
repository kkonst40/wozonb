package com.example.product.api;

import com.example.product.api.dto.CreateProductRequest;
import com.example.product.api.dto.ProductLookupRequest;
import com.example.product.api.dto.ProductLookupResponse;
import com.example.product.api.dto.ProductPageResponse;
import com.example.product.api.dto.ProductResponse;
import com.example.product.api.dto.UpdateProductRequest;
import com.example.product.application.InvalidProductException;
import com.example.product.application.ProductService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
@Validated
public class ProductController {

    private final ProductService productService;
    private final ProductMapper productMapper;

    public ProductController(ProductService productService, ProductMapper productMapper) {
        this.productService = productService;
        this.productMapper = productMapper;
    }

    @GetMapping("/{productId}")
    public ProductResponse get(@PathVariable UUID productId) {
        return productMapper.toResponse(productService.get(productId));
    }

    @PostMapping("/lookup")
    public ProductLookupResponse lookup(@Valid @RequestBody ProductLookupRequest request) {
        List<ProductResponse> items = productService.lookup(request.productIds()).stream()
                .map(productMapper::toResponse)
                .toList();
        return new ProductLookupResponse(items);
    }

    @GetMapping
    public ProductPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID sellerId,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction
    ) {
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(sortDirection(direction), sortProperty(sort))
                        .and(Sort.by(Sort.Direction.ASC, "id"))
        );
        return productMapper.toResponse(productService.list(active, sellerId, q, pageable));
    }

    private Sort.Direction sortDirection(String direction) {
        return switch (direction.trim().toLowerCase(Locale.ROOT)) {
            case "asc" -> Sort.Direction.ASC;
            case "desc" -> Sort.Direction.DESC;
            default -> throw new InvalidProductException("direction must be asc or desc");
        };
    }

    private String sortProperty(String sort) {
        return switch (sort.trim()) {
            case "createdAt" -> "createdAt";
            case "price" -> "unitPrice";
            case "name" -> "name";
            default -> throw new InvalidProductException(
                    "sort must be one of createdAt, price, name"
            );
        };
    }

    @PostMapping
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        ProductResponse response = productMapper.toResponse(
                productService.create(productMapper.toCommand(request))
        );
        return ResponseEntity.created(URI.create("/api/products/" + response.id())).body(response);
    }

    @PutMapping("/{productId}")
    public ProductResponse update(
            @PathVariable UUID productId,
            @Valid @RequestBody UpdateProductRequest request
    ) {
        return productMapper.toResponse(
                productService.update(productId, productMapper.toCommand(request))
        );
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID productId) {
        productService.deactivate(productId);
    }
}
