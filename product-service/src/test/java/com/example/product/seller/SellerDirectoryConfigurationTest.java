package com.example.product.seller;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class SellerDirectoryConfigurationTest {

    private final SellerDirectoryConfiguration configuration = new SellerDirectoryConfiguration();
    private final SellerDirectoryClient stub = mock(SellerDirectoryClient.class);
    private final SellerDirectoryClient http = mock(SellerDirectoryClient.class);

    @Test
    void selectsStubWhenAllowed() {
        assertSame(stub, configuration.sellerDirectoryClient("stub", true, stub, http));
    }

    @Test
    void selectsHttp() {
        assertSame(http, configuration.sellerDirectoryClient("http", false, stub, http));
    }

    @Test
    void rejectsStubWhenNotAllowed() {
        assertThrows(
                IllegalStateException.class,
                () -> configuration.sellerDirectoryClient("stub", false, stub, http)
        );
    }

    @Test
    void rejectsUnsupportedMode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> configuration.sellerDirectoryClient("unknown", false, stub, http)
        );
    }
}
