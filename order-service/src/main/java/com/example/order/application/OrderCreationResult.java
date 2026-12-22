package com.example.order.application;

public record OrderCreationResult(OrderResult order, boolean replayed) {
}
