package com.example.notification.customer;

import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.UUID;

@Component("stubCustomerDirectory")
public class StubCustomerDirectory implements CustomerDirectory {

    @Override
    public CustomerContact lookup(UUID customerId) {
        Objects.requireNonNull(customerId, "customerId must not be null");
        return new CustomerContact(customerId, "customer-" + customerId + "@example.com");
    }
}
