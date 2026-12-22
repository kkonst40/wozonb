package com.example.order.inventory;

public class InventoryContractException extends RuntimeException {

    public InventoryContractException(String message) {
        super(message);
    }

    public InventoryContractException(String message, Throwable cause) {
        super(message, cause);
    }
}
