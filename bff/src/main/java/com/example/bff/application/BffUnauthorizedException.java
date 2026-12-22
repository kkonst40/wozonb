package com.example.bff.application;

public class BffUnauthorizedException extends RuntimeException {

    public BffUnauthorizedException(String message) {
        super(message);
    }
}
