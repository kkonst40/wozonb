package com.example.product.seller;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Local/test stub: any non-null sellerId is treated as existing. Only allowed when
 * app.seller-directory.allow-stub=true; runtime uses the HTTP client.
 */
@Component("stubSellerDirectoryClient")
public class StubSellerDirectoryClient implements SellerDirectoryClient {

    @Override
    public void requireSeller(UUID sellerId) {
        if (sellerId == null) {
            throw new SellerNotFoundException(null);
        }
    }
}
