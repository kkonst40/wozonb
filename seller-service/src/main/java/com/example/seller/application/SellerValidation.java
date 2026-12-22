package com.example.seller.application;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

final class SellerValidation {

    private static final int MAX_EMAIL_LENGTH = 320;
    private static final int MAX_NAME_LENGTH = 200;
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int MAX_PASSWORD_BYTES = 72;
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private SellerValidation() {
    }

    static String normalizeName(String name) {
        if (name == null) {
            throw new InvalidSellerException("name is required");
        }
        String normalized = name.trim();
        if (normalized.isEmpty()) {
            throw new InvalidSellerException("name is required");
        }
        if (normalized.length() > MAX_NAME_LENGTH) {
            throw new InvalidSellerException("name must not exceed " + MAX_NAME_LENGTH + " characters");
        }
        return normalized;
    }

    static String normalizeEmail(String email) {
        if (email == null) {
            throw new InvalidSellerException("email is required");
        }
        String normalized = email.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new InvalidSellerException("email is required");
        }
        if (normalized.length() > MAX_EMAIL_LENGTH) {
            throw new InvalidSellerException("email must not exceed " + MAX_EMAIL_LENGTH + " characters");
        }
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new InvalidSellerException("email must be a valid email address");
        }
        return normalized;
    }

    static void validateNewPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new InvalidSellerException("password is required");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new InvalidSellerException(
                    "password must be at least " + MIN_PASSWORD_LENGTH + " characters"
            );
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new InvalidSellerException(
                    "password must not exceed " + MAX_PASSWORD_BYTES + " bytes"
            );
        }
    }

    static boolean isBcryptCandidate(String rawPassword) {
        return rawPassword != null
                && rawPassword.length() > 0
                && rawPassword.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES;
    }
}
