package com.example.seller.application;

import java.util.UUID;

public class SellerNotFoundException extends RuntimeException {

    public SellerNotFoundException(UUID sellerId) {
        super("Seller not found: " + sellerId);
    }

    public SellerNotFoundException(String message) {
        super(message);
    }
}
