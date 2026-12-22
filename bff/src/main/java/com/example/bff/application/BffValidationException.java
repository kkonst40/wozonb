package com.example.bff.application;

public class BffValidationException extends RuntimeException {

    public BffValidationException(String message) {
        super(message);
    }
}
