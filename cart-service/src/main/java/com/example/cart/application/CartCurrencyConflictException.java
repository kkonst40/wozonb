package com.example.cart.application;

public class CartCurrencyConflictException extends RuntimeException {

    public CartCurrencyConflictException(String message) {
        super(message);
    }
}
