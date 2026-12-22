package com.example.seller.application;

public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException(String email) {
        super("Seller email already exists: " + email);
    }
}
