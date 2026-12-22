package com.example.seller.application;

public class InvalidSellerException extends RuntimeException {

    public InvalidSellerException(String message) {
        super(message);
    }
}
