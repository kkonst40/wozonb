package com.example.bff.application;

public class BffConflictException extends RuntimeException {

    private final String code;

    public BffConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
