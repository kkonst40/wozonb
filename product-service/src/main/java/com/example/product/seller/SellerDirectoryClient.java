package com.example.product.seller;

import java.util.UUID;

public interface SellerDirectoryClient {

    void requireSeller(UUID sellerId);
}
