package com.example.cart.config;

public class CartUnauthorizedException extends RuntimeException {

    public CartUnauthorizedException() {
        super("Invalid or missing bearer token");
    }
}
