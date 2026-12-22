package com.example.order.inventory;

import java.util.List;
import java.util.UUID;

public interface InventoryReservationClient {

    void reserve(UUID orderId, List<InventoryItem> items);

    void release(UUID orderId);
}
