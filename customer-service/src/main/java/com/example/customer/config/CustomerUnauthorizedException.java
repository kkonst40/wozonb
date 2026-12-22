package com.example.customer.config;

public class CustomerUnauthorizedException extends RuntimeException {

    public CustomerUnauthorizedException() {
        super("Invalid or missing bearer token");
    }
}
