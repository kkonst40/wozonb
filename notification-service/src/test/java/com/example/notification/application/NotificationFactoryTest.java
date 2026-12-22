package com.example.notification.application;

import com.example.notification.customer.CustomerContact;
import com.example.notification.customer.CustomerDirectory;
import com.example.notification.domain.NotificationChannel;
import com.example.notification.domain.NotificationType;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationFactoryTest {

    private static final String FROM_ADDRESS = "no-reply@example.com";

    @Test
    void resolvesOrderRecipientThroughCustomerDirectory() {
        UUID customerId = UUID.randomUUID();
        NotificationFactory factory = factory(customerId, "resolved-" + customerId + "@example.com");

        NotificationDraft draft = factory.orderCreated(orderEvent(customerId));

        assertEquals("resolved-" + customerId + "@example.com", draft.recipient());
    }

    @Test
    void resolvesPaymentRecipientThroughCustomerDirectory() {
        UUID customerId = UUID.randomUUID();
        NotificationFactory factory = factory(customerId, "resolved-" + customerId + "@example.com");

        NotificationDraft draft = factory.paymentResult(paymentEvent("SUCCEEDED"), customerId);

        assertEquals("resolved-" + customerId + "@example.com", draft.recipient());
    }

    @Test
    void doesNotInventRecipientWhenCustomerIsUnknown() {
        NotificationFactory factory = new NotificationFactory(
                FROM_ADDRESS,
                customerId -> {
                    throw new AssertionError("Customer directory must not be called");
                }
        );
        UUID orderId = UUID.randomUUID();

        assertThrows(
                TransientNotificationRecipientException.class,
                () -> factory.paymentResult(paymentEvent(orderId, "DECLINED"), null)
        );
    }

    @Test
    void propagatesCustomerDirectoryFailure() {
        NotificationFactory factory = new NotificationFactory(
                FROM_ADDRESS,
                customerId -> {
                    throw new IllegalStateException("customer service unavailable");
                }
        );

        assertThrows(
                IllegalStateException.class,
                () -> factory.orderCreated(orderEvent(UUID.randomUUID()))
        );
    }

    @Test
    void rejectsUnsupportedPaymentStatus() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();

        assertThrows(
                IllegalArgumentException.class,
                () -> factory.paymentResult(paymentEvent(UUID.randomUUID(), "PENDING"), customerId)
        );
    }

    @Test
    void usesPlaceholderGatewayReferenceWhenSucceededEventHasNone() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();

        NotificationDraft draft = factory.paymentResult(
                paymentEvent(UUID.randomUUID(), "SUCCEEDED", "4.25", null, null),
                customerId
        );

        assertTrue(draft.body().contains("Gateway reference: n/a."));
    }

    @Test
    void usesPlaceholderReasonWhenFailedEventHasNoReason() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();

        NotificationDraft draft = factory.paymentResult(
                paymentEvent(UUID.randomUUID(), "FAILED", "4.25", null, null),
                customerId
        );

        assertTrue(draft.body().contains("Reason: payment was declined."));
    }

    @Test
    void roundsAmountsHalfUpToTwoDecimals() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();

        NotificationDraft roundedUp = factory.paymentResult(
                paymentEvent(UUID.randomUUID(), "SUCCEEDED", "4.255", "ref", null),
                customerId
        );
        NotificationDraft padded = factory.paymentResult(
                paymentEvent(UUID.randomUUID(), "SUCCEEDED", "4.2", "ref", null),
                customerId
        );

        assertTrue(roundedUp.body().contains("4.26 USD"));
        assertTrue(padded.body().contains("4.20 USD"));
    }

    @Test
    void orderCreatedUsesTwoDecimalAmountAndShortOrderIdInSubject() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.fromString("12345678-1111-2222-3333-444444444444");
        Instant now = Instant.now();
        OrderEvent event = new OrderEvent(
                UUID.randomUUID(),
                "OrderCreated",
                "Order",
                orderId,
                now,
                new OrderEvent.Payload(
                        orderId,
                        customerId,
                        UUID.randomUUID(),
                        "PENDING",
                        "USD",
                        new BigDecimal("4.2"),
                        now,
                        List.of()
                )
        );

        NotificationDraft draft = factory.orderCreated(event);

        assertEquals(NotificationChannel.EMAIL, draft.channel());
        assertEquals(NotificationType.ORDER_CREATED, draft.type());
        assertEquals("Order 12345678 received", draft.subject());
        assertTrue(draft.body().contains("4.20 USD"));
        assertTrue(draft.body().contains("This is an automated message from " + FROM_ADDRESS + "."));
    }

    @Test
    void paymentSucceededDraftUsesSucceededTypeAndReceivedSubject() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.fromString("12345678-1111-2222-3333-444444444444");

        NotificationDraft draft = factory.paymentResult(
                paymentEvent(orderId, "SUCCEEDED", "4.25", "gateway-ref", null),
                customerId
        );

        assertEquals(NotificationChannel.EMAIL, draft.channel());
        assertEquals(NotificationType.PAYMENT_SUCCEEDED, draft.type());
        assertEquals("customer-" + customerId + "@example.com", draft.recipient());
        assertEquals("Payment for order 12345678 received", draft.subject());
        assertTrue(draft.body().contains("Gateway reference: gateway-ref."));
    }

    @Test
    void paymentDeclinedAndFailedDraftsUseFailedTypeAndFailedSubject() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.fromString("12345678-1111-2222-3333-444444444444");

        for (String status : List.of("DECLINED", "FAILED")) {
            NotificationDraft draft = factory.paymentResult(
                    paymentEvent(orderId, status, "4.25", null, "gateway reason"),
                    customerId
            );

            assertEquals(NotificationChannel.EMAIL, draft.channel());
            assertEquals(NotificationType.PAYMENT_FAILED, draft.type(), status);
            assertEquals("Payment for order 12345678 failed", draft.subject(), status);
            assertTrue(draft.body().contains("Reason: gateway reason."), status);
        }
    }

    @Test
    void paymentTimedOutDraftUsesTimedOutTypeAndSubject() {
        NotificationFactory factory = anyCustomerFactory();
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.fromString("12345678-1111-2222-3333-444444444444");

        NotificationDraft draft = factory.paymentResult(
                paymentEvent(orderId, "TIMED_OUT", "4.25", null, "gateway unresolved"),
                customerId
        );

        assertEquals(NotificationChannel.EMAIL, draft.channel());
        assertEquals(NotificationType.PAYMENT_TIMED_OUT, draft.type());
        assertEquals("customer-" + customerId + "@example.com", draft.recipient());
        assertEquals("Payment for order 12345678 timed out", draft.subject());
        assertTrue(draft.body().contains("The order has been cancelled."));
        assertTrue(draft.body().contains("issue a refund"));
    }

    @Test
    void usesConfiguredFromAddressInBody() {
        NotificationFactory factory = new NotificationFactory(
                "billing@example.com",
                id -> new CustomerContact(id, "customer@example.com")
        );
        UUID customerId = UUID.randomUUID();

        NotificationDraft draft = factory.orderCreated(orderEvent(customerId));

        assertTrue(draft.body().contains("This is an automated message from billing@example.com."));
    }

    private NotificationFactory anyCustomerFactory() {
        return new NotificationFactory(
                FROM_ADDRESS,
                id -> new CustomerContact(id, "customer-" + id + "@example.com")
        );
    }

    private PaymentResultEvent paymentEvent(
            UUID orderId,
            String status,
            String amount,
            String gatewayReference,
            String failureReason
    ) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                switch (status) {
                    case "SUCCEEDED" -> "PaymentSucceeded";
                    case "TIMED_OUT" -> "PaymentTimedOut";
                    default -> "PaymentFailed";
                },
                UUID.randomUUID(),
                orderId,
                null,
                status,
                new BigDecimal(amount),
                "USD",
                gatewayReference,
                failureReason,
                Instant.now()
        );
    }

    private NotificationFactory factory(UUID customerId, String email) {
        CustomerDirectory directory = id -> new CustomerContact(customerId, email);
        return new NotificationFactory(FROM_ADDRESS, directory);
    }

    private OrderEvent orderEvent(UUID customerId) {
        UUID orderId = UUID.randomUUID();
        Instant now = Instant.now();
        return new OrderEvent(
                UUID.randomUUID(),
                "OrderCreated",
                "Order",
                orderId,
                now,
                new OrderEvent.Payload(
                        orderId,
                        customerId,
                        UUID.randomUUID(),
                        "PENDING",
                        "USD",
                        new BigDecimal("4.25"),
                        now,
                        List.of()
                )
        );
    }

    private PaymentResultEvent paymentEvent(String status) {
        return paymentEvent(UUID.randomUUID(), status);
    }

    private PaymentResultEvent paymentEvent(UUID orderId, String status) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                "SUCCEEDED".equals(status) ? "PaymentSucceeded" : "PaymentFailed",
                UUID.randomUUID(),
                orderId,
                null,
                status,
                new BigDecimal("4.25"),
                "USD",
                null,
                null,
                Instant.now()
        );
    }
}
