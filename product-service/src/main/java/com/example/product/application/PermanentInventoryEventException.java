package com.example.product.application;

public class PermanentInventoryEventException extends RuntimeException {

    public PermanentInventoryEventException(String message) {
        super(message);
    }

    public PermanentInventoryEventException(String message, Throwable cause) {
        super(message, cause);
    }
}
