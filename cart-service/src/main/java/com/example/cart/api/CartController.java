package com.example.cart.api;

import com.example.cart.api.dto.AddCartItemRequest;
import com.example.cart.api.dto.CartResponse;
import com.example.cart.api.dto.MergeCartRequest;
import com.example.cart.api.dto.SetCartItemRequest;
import com.example.cart.application.CartService;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v1/customers/{customerId}/cart")
@Validated
public class CartController {

    private final CartService cartService;
    private final CartMapper cartMapper;

    public CartController(CartService cartService, CartMapper cartMapper) {
        this.cartService = cartService;
        this.cartMapper = cartMapper;
    }

    @GetMapping
    public CartResponse get(@PathVariable UUID customerId) {
        return cartMapper.toResponse(cartService.getCart(customerId));
    }

    @PostMapping("/items")
    public CartResponse addItem(
            @PathVariable UUID customerId,
            @Valid @RequestBody AddCartItemRequest request
    ) {
        return cartMapper.toResponse(
                cartService.addItem(customerId, cartMapper.toCommand(request))
        );
    }

    @PutMapping("/items/{productId}")
    public CartResponse setItem(
            @PathVariable UUID customerId,
            @PathVariable UUID productId,
            @Valid @RequestBody SetCartItemRequest request
    ) {
        return cartMapper.toResponse(
                cartService.setItem(customerId, productId, cartMapper.toCommand(request))
        );
    }

    @DeleteMapping("/items/{productId}")
    public CartResponse removeItem(
            @PathVariable UUID customerId,
            @PathVariable UUID productId
    ) {
        return cartMapper.toResponse(cartService.removeItem(customerId, productId));
    }

    @DeleteMapping
    public CartResponse clear(@PathVariable UUID customerId) {
        return cartMapper.toResponse(cartService.clearCart(customerId));
    }

    @PostMapping("/merge")
    public CartResponse merge(
            @PathVariable UUID customerId,
            @Valid @RequestBody MergeCartRequest request
    ) {
        return cartMapper.toResponse(
                cartService.mergeCart(customerId, cartMapper.toCommand(request))
        );
    }
}
