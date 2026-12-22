package com.example.order.catalog;

public class ProductCatalogContractException extends RuntimeException {

    public ProductCatalogContractException(String message) {
        super(message);
    }

    public ProductCatalogContractException(String message, Throwable cause) {
        super(message, cause);
    }
}
