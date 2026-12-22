package com.example.bff.application;

public class BffNotFoundException extends RuntimeException {

    private final String code;

    public BffNotFoundException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
