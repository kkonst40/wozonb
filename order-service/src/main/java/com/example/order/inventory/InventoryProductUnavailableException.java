package com.example.order.inventory;

public class InventoryProductUnavailableException extends RuntimeException {

    public InventoryProductUnavailableException(String message) {
        super(message);
    }
}
