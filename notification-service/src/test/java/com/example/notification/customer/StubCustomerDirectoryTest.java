package com.example.notification.customer;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StubCustomerDirectoryTest {

    @Test
    void returnsDeterministicAddressForCustomer() {
        UUID customerId = UUID.randomUUID();

        CustomerContact contact = new StubCustomerDirectory().lookup(customerId);

        assertEquals(customerId, contact.customerId());
        assertEquals("customer-" + customerId + "@example.com", contact.email());
    }
}
