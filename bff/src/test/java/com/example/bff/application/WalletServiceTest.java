package com.example.bff.application;

import com.example.bff.api.dto.BindPaymentMethodRequest;
import com.example.bff.api.dto.CustomerPaymentMethodResponse;
import com.example.bff.config.BffProperties;
import com.example.bff.upstream.PaymentClient;
import com.example.bff.upstream.dto.PaymentMethodDto;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WalletServiceTest {

    private final PaymentClient paymentClient = mock(PaymentClient.class);
    private final BffProperties properties = new BffProperties(
            "test-session-secret-value",
            java.time.Duration.ofDays(1),
            false,
            "admin-token",
            List.of("http://localhost:5173"),
            "2026-12",
            "test-bff-jwt-secret-at-least-32-bytes-long",
            java.time.Duration.ofMinutes(15),
            java.time.Duration.ofDays(7)
    );
    private final WalletService service = new WalletService(paymentClient, properties);

    @Test
    void bindsProviderTokenAtPaymentServiceWithSessionCustomer() {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        BindPaymentMethodRequest request = new BindPaymentMethodRequest("pm_hosted_1");
        PaymentMethodDto bound = new PaymentMethodDto(
                paymentMethodId,
                customerId,
                "visa",
                "4242",
                12,
                2030,
                "ACTIVE",
                UUID.randomUUID(),
                null,
                true,
                Instant.now(),
                null
        );
        when(paymentClient.bind(any(), eq("key-1"))).thenReturn(bound);

        CustomerPaymentMethodResponse result = service.bind(customerId, request, "key-1");

        assertEquals(paymentMethodId, result.id());
        assertEquals("4242", result.last4());
        assertTrue(result.isDefault());
        ArgumentCaptor<Object> bindBody = ArgumentCaptor.forClass(Object.class);
        verify(paymentClient).bind(bindBody.capture(), eq("key-1"));
        String body = bindBody.getValue().toString();
        assertTrue(body.contains(customerId.toString()));
        assertTrue(body.contains("pm_hosted_1"));
        assertTrue(body.contains("2026-12"));
        assertTrue(body.contains("UNSCHEDULED"));
        verify(paymentClient, never()).listMethods(any());
    }

    @Test
    void trimsProviderPaymentMethodIdBeforeBinding() {
        UUID customerId = UUID.randomUUID();
        PaymentMethodDto bound = methodDto(customerId);
        when(paymentClient.bind(any(), eq("key-2"))).thenReturn(bound);

        CustomerPaymentMethodResponse result = service.bind(
                customerId,
                new BindPaymentMethodRequest("  pm_hosted_2  "),
                "key-2"
        );

        assertEquals(bound.id(), result.id());
        ArgumentCaptor<Object> bindBody = ArgumentCaptor.forClass(Object.class);
        verify(paymentClient).bind(bindBody.capture(), eq("key-2"));
        String body = bindBody.getValue().toString();
        assertTrue(body.contains("providerPaymentMethodId=pm_hosted_2"));
        assertFalse(body.contains(" pm_hosted_2"));
        assertFalse(body.contains("pm_hosted_2 "));
    }

    @Test
    void managesWalletOperationsForSessionCustomer() {
        UUID customerId = UUID.randomUUID();
        PaymentMethodDto method = methodDto(customerId);
        when(paymentClient.listMethods(customerId)).thenReturn(List.of(method));
        when(paymentClient.getMethod(method.id(), customerId)).thenReturn(method);
        when(paymentClient.setDefault(method.id(), customerId)).thenReturn(method);

        List<CustomerPaymentMethodResponse> methods = service.list(customerId);
        CustomerPaymentMethodResponse got = service.get(method.id(), customerId);
        CustomerPaymentMethodResponse defaulted = service.setDefault(method.id(), customerId);
        service.revoke(method.id(), customerId);

        assertEquals(1, methods.size());
        assertEquals(method.id(), methods.getFirst().id());
        assertEquals("4242", methods.getFirst().last4());
        assertEquals(method.id(), got.id());
        assertEquals(method.id(), defaulted.id());
        assertTrue(defaulted.isDefault());
        verify(paymentClient).listMethods(customerId);
        verify(paymentClient).getMethod(method.id(), customerId);
        verify(paymentClient).setDefault(method.id(), customerId);
        verify(paymentClient).revoke(method.id(), customerId);
    }

    @Test
    void rejectsMissingOrTooLongIdempotencyKeyBeforeCallingPaymentService() {
        UUID customerId = UUID.randomUUID();
        BindPaymentMethodRequest request = new BindPaymentMethodRequest("pm_hosted_1");

        assertThrows(BffInvalidIdempotencyKeyException.class,
                () -> service.bind(customerId, request, null));
        assertThrows(BffInvalidIdempotencyKeyException.class,
                () -> service.bind(customerId, request, "   "));
        assertThrows(BffInvalidIdempotencyKeyException.class,
                () -> service.bind(customerId, request, "x".repeat(256)));
        verify(paymentClient, never()).bind(any(), any());
    }

    private static PaymentMethodDto methodDto(UUID customerId) {
        return new PaymentMethodDto(
                UUID.randomUUID(),
                customerId,
                "visa",
                "4242",
                12,
                2030,
                "ACTIVE",
                UUID.randomUUID(),
                null,
                true,
                Instant.now(),
                null
        );
    }
}
