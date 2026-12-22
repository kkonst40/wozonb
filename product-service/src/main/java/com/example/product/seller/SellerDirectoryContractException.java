package com.example.product.seller;

public class SellerDirectoryContractException extends RuntimeException {

    public SellerDirectoryContractException(String message) {
        super(message);
    }

    public SellerDirectoryContractException(String message, Throwable cause) {
        super(message, cause);
    }
}
