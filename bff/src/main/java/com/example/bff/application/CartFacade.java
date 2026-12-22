package com.example.bff.application;

import com.example.bff.api.dto.AddCartItemRequest;
import com.example.bff.api.dto.CustomerCartItemResponse;
import com.example.bff.api.dto.CustomerCartResponse;
import com.example.bff.api.dto.CustomerProductResponse;
import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.api.dto.MergeCartItemRequest;
import com.example.bff.api.dto.MergeCartRequest;
import com.example.bff.api.dto.SetCartItemRequest;
import com.example.bff.upstream.CartClient;
import com.example.bff.upstream.ProductClient;
import com.example.bff.upstream.UpstreamHttpException;
import com.example.bff.upstream.dto.CartSnapshotDto;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductLookupDto;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class CartFacade {

    private final CartClient cartClient;
    private final ProductClient productClient;
    private final MediaFacade mediaFacade;

    public CartFacade(CartClient cartClient, ProductClient productClient, MediaFacade mediaFacade) {
        this.cartClient = cartClient;
        this.productClient = productClient;
        this.mediaFacade = mediaFacade;
    }

    public CustomerCartResponse getCart(UUID customerId) {
        return enrich(cartClient.getCart(customerId));
    }

    public CustomerCartResponse addItem(UUID customerId, AddCartItemRequest request) {
        ProductDto product = requireAvailableProduct(request.productId());
        return enrich(cartClient.addItem(
                customerId,
                product.id(),
                request.quantity(),
                product.currency()
        ));
    }

    public CustomerCartResponse setItem(
            UUID customerId,
            UUID productId,
            SetCartItemRequest request
    ) {
        ProductDto product = requireAvailableProduct(productId);
        return enrich(cartClient.setItem(
                customerId,
                productId,
                request.quantity(),
                product.currency()
        ));
    }

    public CustomerCartResponse removeItem(UUID customerId, UUID productId) {
        return enrich(cartClient.removeItem(customerId, productId));
    }

    public CustomerCartResponse clearCart(UUID customerId) {
        return enrich(cartClient.clearCart(customerId));
    }

    public CustomerCartResponse mergeCart(UUID customerId, MergeCartRequest request) {
        List<UUID> productIds = request.items().stream()
                .map(MergeCartItemRequest::productId)
                .distinct()
                .toList();
        ProductLookupDto lookup = productClient.lookup(productIds);
        Map<UUID, ProductDto> products = lookup == null || lookup.items() == null
                ? Map.of()
                : lookup.items().stream().collect(Collectors.toMap(
                        ProductDto::id,
                        Function.identity(),
                        (left, right) -> left
                ));

        String currency = null;
        List<CartClient.CartItemQuantity> items = new ArrayList<>();
        for (MergeCartItemRequest item : request.items()) {
            ProductDto product = products.get(item.productId());
            if (product == null) {
                throw new BffNotFoundException(
                        "product_not_found",
                        "Product not found: " + item.productId()
                );
            }
            if (!product.active()) {
                throw new BffConflictException(
                        "product_not_available",
                        "Product is not available: " + item.productId()
                );
            }
            if (currency == null) {
                currency = product.currency();
            } else if (!currency.equals(product.currency())) {
                throw new BffConflictException(
                        "cart_currency_conflict",
                        "All cart items must use the same currency"
                );
            }
            items.add(new CartClient.CartItemQuantity(item.productId(), item.quantity()));
        }
        return enrich(cartClient.mergeCart(customerId, currency, items));
    }

    private ProductDto requireAvailableProduct(UUID productId) {
        ProductDto product;
        try {
            product = productClient.get(productId);
        } catch (UpstreamHttpException exception) {
            if (exception.status() == 404) {
                throw new BffNotFoundException(
                        "product_not_found",
                        "Product not found: " + productId
                );
            }
            throw exception;
        }
        if (!product.active()) {
            throw new BffConflictException(
                    "product_not_available",
                    "Product is not available: " + productId
            );
        }
        return product;
    }

    private CustomerCartResponse enrich(CartSnapshotDto cart) {
        List<CartSnapshotDto.CartItemDto> cartItems = cart.items() == null
                ? List.of()
                : cart.items();
        if (cartItems.isEmpty()) {
            return new CustomerCartResponse(
                    List.of(),
                    0,
                    zeroAmount(),
                    cart.currency(),
                    cart.updatedAt()
            );
        }

        List<UUID> productIds = cartItems.stream()
                .map(CartSnapshotDto.CartItemDto::productId)
                .distinct()
                .toList();
        ProductLookupDto lookup = productClient.lookup(productIds);
        Map<UUID, ProductDto> products = lookup == null || lookup.items() == null
                ? Map.of()
                : lookup.items().stream().collect(Collectors.toMap(
                        ProductDto::id,
                        Function.identity(),
                        (left, right) -> left
                ));
        Map<UUID, List<MediaImageDto>> images = mediaFacade.productImagesBatch(productIds);

        List<CustomerCartItemResponse> items = new ArrayList<>();
        int totalQuantity = 0;
        BigDecimal totalAmount = zeroAmount();
        for (CartSnapshotDto.CartItemDto item : cartItems) {
            totalQuantity += item.quantity();
            CustomerProductResponse productView = null;
            String unavailableReason = null;
            BigDecimal lineTotal = null;
            ProductDto product = products.get(item.productId());
            if (product == null) {
                unavailableReason = "product_not_found";
            } else {
                productView = CustomerViewMapper.product(
                        product,
                        images.getOrDefault(product.id(), List.of())
                );
                if (!product.active()) {
                    unavailableReason = "product_inactive";
                } else if (product.availableQuantity() <= 0) {
                    unavailableReason = "out_of_stock";
                } else if (product.availableQuantity() < item.quantity()) {
                    unavailableReason = "insufficient_stock";
                } else {
                    lineTotal = product.unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
                    totalAmount = totalAmount.add(lineTotal);
                }
            }
            items.add(new CustomerCartItemResponse(
                    item.productId(),
                    item.quantity(),
                    unavailableReason == null,
                    unavailableReason,
                    productView,
                    lineTotal
            ));
        }
        return new CustomerCartResponse(
                items,
                totalQuantity,
                totalAmount,
                cart.currency(),
                cart.updatedAt()
        );
    }

    private BigDecimal zeroAmount() {
        return BigDecimal.ZERO.setScale(2);
    }
}
