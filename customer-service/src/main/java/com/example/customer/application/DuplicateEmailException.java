package com.example.customer.application;

public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException(String email) {
        super("Customer with email already exists: " + email);
    }
}
