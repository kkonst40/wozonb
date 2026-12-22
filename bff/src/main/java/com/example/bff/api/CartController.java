package com.example.bff.api;

import com.example.bff.api.dto.AddCartItemRequest;
import com.example.bff.api.dto.CustomerCartResponse;
import com.example.bff.api.dto.MergeCartRequest;
import com.example.bff.api.dto.SetCartItemRequest;
import com.example.bff.application.CartFacade;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
@RequestMapping("/api/cart")
@Validated
public class CartController {

    private final CartFacade cartFacade;

    public CartController(CartFacade cartFacade) {
        this.cartFacade = cartFacade;
    }

    @GetMapping
    public CustomerCartResponse get(@AuthenticationPrincipal Jwt jwt) {
        return cartFacade.getCart(customerId(jwt));
    }

    @PostMapping("/items")
    public CustomerCartResponse addItem(
            @Valid @RequestBody AddCartItemRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return cartFacade.addItem(customerId(jwt), request);
    }

    @PutMapping("/items/{productId}")
    public CustomerCartResponse setItem(
            @PathVariable UUID productId,
            @Valid @RequestBody SetCartItemRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return cartFacade.setItem(customerId(jwt), productId, request);
    }

    @DeleteMapping("/items/{productId}")
    public CustomerCartResponse removeItem(
            @PathVariable UUID productId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return cartFacade.removeItem(customerId(jwt), productId);
    }

    @DeleteMapping
    public CustomerCartResponse clear(@AuthenticationPrincipal Jwt jwt) {
        return cartFacade.clearCart(customerId(jwt));
    }

    @PostMapping("/merge")
    public CustomerCartResponse merge(
            @Valid @RequestBody MergeCartRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return cartFacade.mergeCart(customerId(jwt), request);
    }

    private UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
