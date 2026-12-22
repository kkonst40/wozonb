package com.example.media.domain;

import java.util.Locale;

public enum MediaVariant {
    ORIGINAL(0),
    LARGE(1920),
    MEDIUM(800),
    THUMB(256);

    private final int maxDimension;

    MediaVariant(int maxDimension) {
        this.maxDimension = maxDimension;
    }

    public int maxDimension() {
        return maxDimension;
    }

    public static MediaVariant parse(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            return MediaVariant.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
