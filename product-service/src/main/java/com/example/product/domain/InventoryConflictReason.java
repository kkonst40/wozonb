package com.example.product.domain;

public enum InventoryConflictReason {
    INSUFFICIENT_STOCK_AFTER_EXPIRY,
    SUCCEEDED_AFTER_RELEASE,
    FAILED_AFTER_CONFIRMED,
    RESERVATION_NOT_FOUND,
    STOCK_INCONSISTENCY,
    OTHER
}
