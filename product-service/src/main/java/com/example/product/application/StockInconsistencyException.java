package com.example.product.application;

public class StockInconsistencyException extends RuntimeException {

    public StockInconsistencyException(String message) {
        super(message);
    }
}
