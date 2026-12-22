package com.example.seller.config;

public class SellerUnauthorizedException extends RuntimeException {

    public SellerUnauthorizedException() {
        super("Missing or invalid Bearer token");
    }
}
