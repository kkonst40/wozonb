package com.example.bff.api;

import com.example.bff.api.dto.CustomerProductLookupResponse;
import com.example.bff.api.dto.CustomerProductPageResponse;
import com.example.bff.api.dto.CustomerProductResponse;
import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.api.dto.ProductLookupRequest;
import com.example.bff.application.CustomerViewMapper;
import com.example.bff.application.MediaFacade;
import com.example.bff.upstream.ProductClient;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductLookupDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
@Validated
public class CatalogController {

    private final ProductClient productClient;
    private final MediaFacade mediaFacade;

    public CatalogController(ProductClient productClient, MediaFacade mediaFacade) {
        this.productClient = productClient;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public CustomerProductPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID sellerId,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "createdAt") String sort,
            @RequestParam(defaultValue = "desc") String direction
    ) {
        return CustomerViewMapper.productPage(
                mediaFacade.enrich(productClient.list(active, sellerId, q, sort, direction, page, size))
        );
    }

    @PostMapping("/lookup")
    public CustomerProductLookupResponse lookup(@Valid @RequestBody ProductLookupRequest request) {
        ProductLookupDto lookup = productClient.lookup(request.productIds());
        List<ProductDto> products = lookup == null || lookup.items() == null
                ? List.of()
                : lookup.items();
        Map<UUID, List<MediaImageDto>> images = mediaFacade.productImagesBatch(
                products.stream().map(ProductDto::id).distinct().toList()
        );
        List<CustomerProductResponse> items = products.stream()
                .map(product -> CustomerViewMapper.product(
                        product,
                        images.getOrDefault(product.id(), List.of())
                ))
                .toList();
        return new CustomerProductLookupResponse(items);
    }

    @GetMapping("/{productId}")
    public CustomerProductResponse get(@PathVariable UUID productId) {
        return CustomerViewMapper.product(mediaFacade.enrich(productClient.get(productId)));
    }
}
