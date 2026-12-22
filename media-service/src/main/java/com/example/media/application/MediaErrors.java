package com.example.media.application;

public final class MediaErrors {

    private MediaErrors() {
    }

    public static class NotFound extends RuntimeException {
        public NotFound(String message) {
            super(message);
        }
    }

    public static class InvalidImage extends RuntimeException {
        public InvalidImage(String message) {
            super(message);
        }
    }

    public static class UnsupportedType extends RuntimeException {
        public UnsupportedType(String message) {
            super(message);
        }
    }

    public static class TooLarge extends RuntimeException {
        public TooLarge(String message) {
            super(message);
        }
    }

    public static class LimitExceeded extends RuntimeException {
        public LimitExceeded(String message) {
            super(message);
        }
    }

    public static class ReorderConflict extends RuntimeException {
        public ReorderConflict(String message) {
            super(message);
        }
    }

    public static class InvalidRequest extends RuntimeException {
        public InvalidRequest(String message) {
            super(message);
        }
    }

    public static class StorageUnavailable extends RuntimeException {
        public StorageUnavailable(String message, Throwable cause) {
            super(message, cause);
        }

        public StorageUnavailable(String message) {
            super(message);
        }
    }
}
