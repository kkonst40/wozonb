package com.example.notification.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class NotificationGatewayConfigurationTest {

    private final NotificationGatewayConfiguration configuration = new NotificationGatewayConfiguration();
    private final NotificationGateway stub = mock(NotificationGateway.class);
    private final NotificationGateway http = mock(NotificationGateway.class);

    @Test
    void selectsConfiguredGatewayDelegate() {
        assertSame(stub, configuration.gatewayDelegate("stub", stub, http));
        assertSame(http, configuration.gatewayDelegate("http", stub, http));
    }

    @Test
    void rejectsUnknownMode() {
        assertThrows(
                IllegalArgumentException.class,
                () -> configuration.gatewayDelegate("other", stub, http)
        );
    }
}
