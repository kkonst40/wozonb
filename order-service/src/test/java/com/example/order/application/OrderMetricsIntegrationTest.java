package com.example.order.application;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.PaymentResultEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class OrderMetricsIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    void createOrderIncrementsCounterTimerAndPendingGauge() {
        double createdBefore = counter("orders.created", "currency", "USD");
        Timer creationDurationBefore = meterRegistry.find("orders.creation.duration")
                .tag("currency", "USD")
                .timer();
        double durationBefore = creationDurationBefore == null ? 0 : creationDurationBefore.count();

        createOrder("USD");

        assertEquals(createdBefore + 1.0, counter("orders.created", "currency", "USD"));
        Timer creationDuration = meterRegistry.find("orders.creation.duration")
                .tag("currency", "USD")
                .timer();
        assertNotNull(creationDuration);
        assertEquals(durationBefore + 1.0, creationDuration.count());

        assertNotNull(meterRegistry.find("orders.outbox.pending").gauge());
    }

    @Test
    void paymentResultOutcomesAreCountedWithBoundedLabels() {
        OrderResult order = createOrder("USD");
        PaymentResultEvent succeeded = paymentEvent(order.id(), order.customerId(), "PaymentSucceeded", "SUCCEEDED", "21.25");

        double confirmedBefore = counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "confirmed");
        paymentResultHandler.handle(succeeded);
        assertEquals(confirmedBefore + 1.0, counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "confirmed"));

        double duplicateBefore = counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "duplicate");
        paymentResultHandler.handle(succeeded);
        assertEquals(duplicateBefore + 1.0, counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "duplicate"));

        Timer resultDuration = meterRegistry.find("orders.payment.result.duration")
                .tag("outcome", "confirmed")
                .timer();
        assertNotNull(resultDuration);
        assertEquals(1, resultDuration.count());

        OrderResult declinedOrder = createOrder("USD");
        PaymentResultEvent declined = paymentEvent(declinedOrder.id(), declinedOrder.customerId(), "PaymentFailed", "DECLINED", "21.25");
        double cancelledBefore = counter(
                "orders.payment.results", "status", "DECLINED", "outcome", "cancelled");
        paymentResultHandler.handle(declined);
        assertEquals(cancelledBefore + 1.0, counter(
                "orders.payment.results", "status", "DECLINED", "outcome", "cancelled"));

        PaymentResultEvent mismatched = paymentEvent(declinedOrder.id(), declinedOrder.customerId(), "PaymentSucceeded", "SUCCEEDED", "10.00");
        double mismatchBefore = counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "mismatch");
        assertThrows(PermanentPaymentResultException.class, () -> paymentResultHandler.handle(mismatched));
        assertEquals(mismatchBefore + 1.0, counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "mismatch"));

        PaymentResultEvent unknownOrder = paymentEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "PaymentSucceeded",
                "SUCCEEDED",
                "21.25"
        );
        double unknownBefore = counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "unknown_order");
        assertThrows(PermanentPaymentResultException.class, () -> paymentResultHandler.handle(unknownOrder));
        assertEquals(unknownBefore + 1.0, counter(
                "orders.payment.results", "status", "SUCCEEDED", "outcome", "unknown_order"));

        PaymentResultEvent invalid = paymentEvent(order.id(), order.customerId(), "PaymentSucceeded", "BOGUS", "21.25");
        double invalidBefore = counter(
                "orders.payment.results", "status", "UNKNOWN", "outcome", "invalid");
        assertThrows(PermanentPaymentResultException.class, () -> paymentResultHandler.handle(invalid));
        assertEquals(invalidBefore + 1.0, counter(
                "orders.payment.results", "status", "UNKNOWN", "outcome", "invalid"));
    }

    private OrderResult createOrder(String currency) {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                currency,
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

    private PaymentResultEvent paymentEvent(
            UUID orderId,
            UUID customerId,
            String eventType,
            String status,
            String amount
    ) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                UUID.randomUUID(),
                orderId,
                customerId,
                status,
                new BigDecimal(amount),
                "USD",
                null,
                null,
                Instant.now()
        );
    }

    private double counter(String name, String... tags) {
        Counter counter = meterRegistry.find(name).tags(tags).counter();
        return counter == null ? 0.0 : counter.count();
    }
}
