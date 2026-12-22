package com.example.product.application;

import java.util.UUID;

public class StockBelowReservedException extends RuntimeException {

    private final UUID productId;
    private final int requestedOnHand;
    private final int reserved;

    public StockBelowReservedException(UUID productId, int requestedOnHand, int reserved) {
        super("On-hand quantity " + requestedOnHand
                + " is below reserved quantity " + reserved
                + " for product " + productId);
        this.productId = productId;
        this.requestedOnHand = requestedOnHand;
        this.reserved = reserved;
    }

    public UUID getProductId() {
        return productId;
    }

    public int getRequestedOnHand() {
        return requestedOnHand;
    }

    public int getReserved() {
        return reserved;
    }
}
