package com.example.bff.application;

import com.example.bff.api.dto.CustomerNotificationPageResponse;
import com.example.bff.api.dto.CustomerNotificationResponse;
import com.example.bff.api.dto.CustomerPaymentMethodResponse;
import com.example.bff.api.dto.CustomerPaymentResponse;
import com.example.bff.api.dto.CustomerProductPageResponse;
import com.example.bff.api.dto.CustomerProductResponse;
import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import com.example.bff.upstream.dto.PaymentDto;
import com.example.bff.upstream.dto.PaymentMethodDto;
import com.example.bff.upstream.dto.ProductDto;
import com.example.bff.upstream.dto.ProductPageDto;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomerViewMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant CREATED_AT = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void mapsProductAndProductPageToStorefrontFieldsOnly() throws Exception {
        UUID productId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        ProductDto product = new ProductDto(
                productId,
                "COFFEE",
                sellerId,
                "Coffee",
                "Roasted coffee beans",
                new BigDecimal("21.25"),
                "USD",
                true,
                100,
                10,
                false,
                7L,
                3L,
                CREATED_AT,
                CREATED_AT
        );

        CustomerProductResponse response = CustomerViewMapper.product(product);

        assertEquals(productId, response.id());
        assertEquals("COFFEE", response.sku());
        assertEquals(sellerId, response.sellerId());
        assertEquals("Coffee", response.name());
        assertEquals("Roasted coffee beans", response.description());
        assertEquals(new BigDecimal("21.25"), response.unitPrice());
        assertEquals("USD", response.currency());
        assertTrue(response.active());
        assertEquals(100, response.availableQuantity());
        assertFalse(response.lowStock());

        String productJson = JSON.writeValueAsString(response);
        assertFalse(productJson.contains("version"));
        assertFalse(productJson.contains("stockVersion"));
        assertFalse(productJson.contains("lowStockThreshold"));
        assertFalse(productJson.contains("createdAt"));
        assertFalse(productJson.contains("updatedAt"));

        CustomerProductPageResponse page = CustomerViewMapper.productPage(
                new ProductPageDto(List.of(product), 1, 5, 1, 1)
        );
        assertEquals(1, page.items().size());
        assertEquals(productId, page.items().getFirst().id());
        assertEquals(1, page.page());
        assertEquals(5, page.size());
        assertEquals(1, page.totalElements());
        assertEquals(1, page.totalPages());

        CustomerProductPageResponse emptyPage = CustomerViewMapper.productPage(
                new ProductPageDto(null, 0, 20, 0, 0)
        );
        assertTrue(emptyPage.items().isEmpty());
        assertEquals(0, emptyPage.totalElements());
    }

    @Test
    void mapsPaymentMethodWithoutInternalIdentifiers() throws Exception {
        UUID paymentMethodId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        PaymentMethodDto method = new PaymentMethodDto(
                paymentMethodId,
                customerId,
                "visa",
                "4242",
                12,
                2030,
                "ACTIVE",
                mandateId,
                new PaymentMethodDto.NextActionDto("3DS", "challenge-1"),
                true,
                CREATED_AT,
                null
        );

        CustomerPaymentMethodResponse response = CustomerViewMapper.paymentMethod(method);

        assertEquals(paymentMethodId, response.id());
        assertEquals("visa", response.brand());
        assertEquals("4242", response.last4());
        assertEquals(12, response.expMonth());
        assertEquals(2030, response.expYear());
        assertEquals("ACTIVE", response.status());
        assertTrue(response.isDefault());
        assertEquals(CREATED_AT, response.createdAt());
        assertNull(response.revokedAt());

        String json = JSON.writeValueAsString(response);
        assertFalse(json.contains("customerId"));
        assertFalse(json.contains("mandateId"));
        assertFalse(json.contains("nextAction"));
    }

    @Test
    void normalizesPaymentStatusAndSafeFailureReason() throws Exception {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        assertNull(CustomerViewMapper.payment(null));

        assertEquals("PENDING", payment(paymentId, orderId, customerId, null, null).status());
        assertNull(payment(paymentId, orderId, customerId, null, null).failureReason());
        assertEquals("PENDING", payment(paymentId, orderId, customerId, "PROCESSING", null).status());
        assertEquals("PENDING", payment(paymentId, orderId, customerId, "RECONCILIATION_REQUIRED", null).status());
        assertEquals("PENDING", payment(paymentId, orderId, customerId, "MANUAL_RECONCILIATION_REQUIRED", null).status());
        assertEquals("PENDING", payment(paymentId, orderId, customerId, "RECONCILING", null).status());
        assertEquals("PENDING", payment(paymentId, orderId, customerId, "UNKNOWN_STATUS", null).status());

        CustomerPaymentResponse succeeded = payment(paymentId, orderId, customerId, "SUCCEEDED", null);
        assertEquals("SUCCEEDED", succeeded.status());
        assertNull(succeeded.failureReason());

        CustomerPaymentResponse insufficientFunds = payment(
                paymentId,
                orderId,
                customerId,
                "DECLINED",
                "insufficient_funds"
        );
        assertEquals("DECLINED", insufficientFunds.status());
        assertEquals("Insufficient funds", insufficientFunds.failureReason());

        CustomerPaymentResponse declined = payment(paymentId, orderId, customerId, "DECLINED", "do_not_honor");
        assertEquals("DECLINED", declined.status());
        assertEquals("Payment was declined", declined.failureReason());

        CustomerPaymentResponse failed = payment(paymentId, orderId, customerId, "FAILED", null);
        assertEquals("FAILED", failed.status());
        assertEquals("Payment could not be processed", failed.failureReason());

        String json = JSON.writeValueAsString(insufficientFunds);
        assertFalse(json.contains("customerId"));
        assertFalse(json.contains("paymentMethodId"));
        assertFalse(json.contains("declineCode"));
        assertFalse(json.contains("gatewayReference"));
        assertFalse(json.contains("lastError"));
        assertFalse(json.contains("attemptCount"));
        assertFalse(json.contains("reconciliationAttemptCount"));
        assertFalse(json.contains("manualRetryCount"));
        assertFalse(json.contains("manualReconciliationSince"));
    }

    @Test
    void mapsNotificationAndNotificationPageWithoutDeliveryInternals() throws Exception {
        UUID notificationId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        NotificationDto notification = new NotificationDto(
                notificationId,
                orderId,
                UUID.randomUUID(),
                customerId,
                "EMAIL",
                "ORDER_CREATED",
                "customer@example.com",
                "Order received",
                "Hello",
                "ACCEPTED",
                2,
                "internal delivery warning",
                CREATED_AT,
                CREATED_AT,
                CREATED_AT,
                null
        );

        CustomerNotificationResponse response = CustomerViewMapper.notification(notification);

        assertEquals(notificationId, response.id());
        assertEquals(orderId, response.orderId());
        assertEquals("ORDER_CREATED", response.type());
        assertEquals("Order received", response.subject());
        assertEquals("Hello", response.body());
        assertEquals("ACCEPTED", response.status());
        assertEquals(CREATED_AT, response.createdAt());
        assertNull(response.readAt());

        String json = JSON.writeValueAsString(response);
        assertFalse(json.contains("customerId"));
        assertFalse(json.contains("paymentId"));
        assertFalse(json.contains("channel"));
        assertFalse(json.contains("recipient"));
        assertFalse(json.contains("attemptCount"));
        assertFalse(json.contains("lastError"));
        assertFalse(json.contains("acceptedAt"));
        assertFalse(json.contains("sentAt"));

        CustomerNotificationPageResponse page = CustomerViewMapper.notificationPage(
                new NotificationPageDto(List.of(notification), 0, 20, 1, 1)
        );
        assertEquals(1, page.items().size());
        assertEquals(notificationId, page.items().getFirst().id());

        CustomerNotificationPageResponse emptyPage = CustomerViewMapper.notificationPage(
                new NotificationPageDto(null, 0, 20, 0, 0)
        );
        assertTrue(emptyPage.items().isEmpty());
    }

    private static CustomerPaymentResponse payment(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            String status,
            String declineCode
    ) {
        return CustomerViewMapper.payment(new PaymentDto(
                paymentId,
                orderId,
                customerId,
                status,
                new BigDecimal("42.50"),
                "USD",
                UUID.randomUUID(),
                "visa",
                "4242",
                declineCode,
                "internal gateway detail",
                "gw_test",
                2,
                1,
                3,
                CREATED_AT,
                CREATED_AT,
                null
        ));
    }
}
