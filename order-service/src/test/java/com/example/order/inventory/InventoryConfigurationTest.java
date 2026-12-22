package com.example.order.inventory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class InventoryConfigurationTest {

    private final InventoryConfiguration configuration = new InventoryConfiguration();
    private final InventoryReservationClient stub = mock(InventoryReservationClient.class);
    private final InventoryReservationClient http = mock(InventoryReservationClient.class);

    @Test
    void selectsStubWhenAllowed() {
        assertSame(stub, configuration.inventoryReservationClient("stub", true, stub, http));
    }

    @Test
    void selectsHttp() {
        assertSame(http, configuration.inventoryReservationClient("http", false, stub, http));
    }

    @Test
    void rejectsStubWhenNotAllowed() {
        assertThrows(
                IllegalStateException.class,
                () -> configuration.inventoryReservationClient("stub", false, stub, http)
        );
    }

    @Test
    void rejectsUnsupportedMode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> configuration.inventoryReservationClient("unknown", false, stub, http)
        );
    }
}
