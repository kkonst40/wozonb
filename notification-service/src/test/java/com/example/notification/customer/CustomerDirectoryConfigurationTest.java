package com.example.notification.customer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class CustomerDirectoryConfigurationTest {

    private final CustomerDirectoryConfiguration configuration = new CustomerDirectoryConfiguration();
    private final CustomerDirectory stub = new StubCustomerDirectory();
    private final CustomerDirectory http = mock(CustomerDirectory.class);

    @Test
    void selectsStubDirectoryOnlyWhenSyntheticContactsAreAllowed() {
        assertSame(stub, configuration.customerDirectory("stub", true, stub, http));
        assertThrows(
                IllegalStateException.class,
                () -> configuration.customerDirectory("stub", false, stub, http)
        );
    }

    @Test
    void selectsHttpDirectory() {
        assertSame(http, configuration.customerDirectory("http", false, stub, http));
    }

    @Test
    void rejectsUnknownMode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> configuration.customerDirectory("other", true, stub, http)
        );
    }
}
