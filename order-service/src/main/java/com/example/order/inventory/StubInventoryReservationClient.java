package com.example.order.inventory;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component("stubInventoryReservationClient")
public class StubInventoryReservationClient implements InventoryReservationClient {

    @Override
    public void reserve(UUID orderId, List<InventoryItem> items) {
        // The stub accepts every reservation; it is used by tests and local stub mode.
    }

    @Override
    public void release(UUID orderId) {
        // Nothing to release in stub mode.
    }
}
