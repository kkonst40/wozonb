package com.example.cart.application;

public class CartQuantityExceededException extends RuntimeException {

    public CartQuantityExceededException(String message) {
        super(message);
    }
}
