package com.example.media.domain;

public enum MediaEntityType {
    PRODUCT,
    SELLER,
    CUSTOMER,
    SITE_BANNER;

    public boolean singleImage() {
        return this == SELLER || this == CUSTOMER;
    }
}
