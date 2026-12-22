package com.example.order.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class ProductCatalogConfigurationTest {

    private final ProductCatalogConfiguration configuration = new ProductCatalogConfiguration();
    private final ProductCatalog stub = mock(ProductCatalog.class);
    private final ProductCatalog http = mock(ProductCatalog.class);

    @Test
    void selectsStubWhenAllowed() {
        assertSame(stub, configuration.productCatalog("stub", true, stub, http));
    }

    @Test
    void selectsHttp() {
        assertSame(http, configuration.productCatalog("http", false, stub, http));
    }

    @Test
    void rejectsStubWhenNotAllowed() {
        assertThrows(
                IllegalStateException.class,
                () -> configuration.productCatalog("stub", false, stub, http)
        );
    }

    @Test
    void rejectsUnsupportedMode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> configuration.productCatalog("unknown", false, stub, http)
        );
    }
}
