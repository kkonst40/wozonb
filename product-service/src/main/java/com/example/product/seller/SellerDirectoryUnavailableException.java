package com.example.product.seller;

public class SellerDirectoryUnavailableException extends RuntimeException {

    public SellerDirectoryUnavailableException(String message) {
        super(message);
    }

    public SellerDirectoryUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
