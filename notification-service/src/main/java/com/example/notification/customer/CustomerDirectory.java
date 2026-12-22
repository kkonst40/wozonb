package com.example.notification.customer;

import java.util.UUID;

public interface CustomerDirectory {

    CustomerContact lookup(UUID customerId);
}
