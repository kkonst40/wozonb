package com.example.order.api;

import com.example.order.TestcontainersConfiguration;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderResult;
import com.example.order.application.OrderService;
import com.example.order.application.PaymentResultHandler;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.messaging.contract.PaymentResultEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class PaymentConflictControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderService orderService;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @BeforeEach
    void clearConflicts() {
        jdbcTemplate.update("DELETE FROM payment_conflicts");
    }

    @Test
    void listsResolvesAndAuditsConflictWithoutChangingTerminalOrder() throws Exception {
        OrderResult order = createOrder();
        paymentResultHandler.handle(event(order, "PaymentTimedOut", "TIMED_OUT"));
        PaymentResultEvent succeeded = event(order, "PaymentSucceeded", "SUCCEEDED");
        paymentResultHandler.handle(succeeded);

        UUID conflictId = jdbcTemplate.queryForObject(
                "SELECT id FROM payment_conflicts WHERE event_id = ?",
                UUID.class,
                succeeded.eventId()
        );
        double openBefore = openConflicts();

        mockMvc.perform(get("/api/admin/payment-conflicts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(conflictId.toString()))
                .andExpect(jsonPath("$.items[0].eventId").value(succeeded.eventId().toString()))
                .andExpect(jsonPath("$.items[0].orderId").value(order.id().toString()))
                .andExpect(jsonPath("$.items[0].reason").value("SUCCEEDED_AFTER_CANCELLED"))
                .andExpect(jsonPath("$.items[0].currentOrderStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].incomingStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.items[0].resolvedAt").doesNotExist())
                .andExpect(jsonPath("$.items[0].resolution").doesNotExist())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));

        mockMvc.perform(get("/api/admin/payment-conflicts").param("resolved", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/admin/payment-conflicts")
                        .param("reason", "FAILED_AFTER_CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "REFUND_CONFIRMED",
                                  "operator": "ops-admin",
                                  "note": "Refund completed in PSP"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(conflictId.toString()))
                .andExpect(jsonPath("$.resolution").value("REFUND_CONFIRMED"))
                .andExpect(jsonPath("$.resolvedBy").value("ops-admin"))
                .andExpect(jsonPath("$.notes").value("Refund completed in PSP"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());

        assertEquals(openBefore - 1.0, openConflicts());
        assertEquals("CANCELLED", orderStatus(order.id()));
        assertEquals("PAYMENT_TIMEOUT", jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM orders WHERE id = ?",
                String.class,
                order.id()
        ));
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ?",
                Integer.class,
                order.id()
        ));

        mockMvc.perform(get("/api/admin/payment-conflicts").param("resolved", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(conflictId.toString()))
                .andExpect(jsonPath("$.items[0].resolution").value("REFUND_CONFIRMED"));

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "ACKNOWLEDGED",
                                  "operator": "ops-admin",
                                  "note": "Second attempt"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("payment_conflict_resolved"));
    }

    @Test
    void acknowledgesConfirmedOrderConflictWithoutReversingOrder() throws Exception {
        OrderResult order = createOrder();
        paymentResultHandler.handle(event(order, "PaymentSucceeded", "SUCCEEDED"));
        PaymentResultEvent failed = event(order, "PaymentFailed", "FAILED");
        paymentResultHandler.handle(failed);

        UUID conflictId = jdbcTemplate.queryForObject(
                "SELECT id FROM payment_conflicts WHERE event_id = ?",
                UUID.class,
                failed.eventId()
        );

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "REFUND_CONFIRMED",
                                  "operator": "ops-admin",
                                  "note": "Not allowed for confirmed order"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_payment_conflict_resolution"));
        assertEquals(null, jdbcTemplate.queryForObject(
                "SELECT resolved_at FROM payment_conflicts WHERE id = ?",
                Instant.class,
                conflictId
        ));

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "ACKNOWLEDGED",
                                  "operator": "ops-admin",
                                  "note": "Checked PSP report, order remains confirmed"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolution").value("ACKNOWLEDGED"));

        assertEquals("CONFIRMED", orderStatus(order.id()));
        assertEquals(null, jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM orders WHERE id = ?",
                String.class,
                order.id()
        ));
    }

    @Test
    void validatesConflictResolutionRequests() throws Exception {
        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "ACKNOWLEDGED",
                                  "operator": "ops-admin",
                                  "note": "Missing conflict"
                                }
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("payment_conflict_not_found"));

        OrderResult order = createOrder();
        paymentResultHandler.handle(event(order, "PaymentFailed", "DECLINED"));
        PaymentResultEvent succeeded = event(order, "PaymentSucceeded", "SUCCEEDED");
        paymentResultHandler.handle(succeeded);
        UUID conflictId = jdbcTemplate.queryForObject(
                "SELECT id FROM payment_conflicts WHERE event_id = ?",
                UUID.class,
                succeeded.eventId()
        );

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "ACKNOWLEDGED",
                                  "operator": "ops-admin",
                                  "note": " "
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/api/admin/payment-conflicts/{id}/resolve", conflictId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution": "BOGUS",
                                  "operator": "ops-admin",
                                  "note": "bad resolution"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/admin/payment-conflicts").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/admin/payment-conflicts").param("reason", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    private OrderResult createOrder() {
        return orderService.createOrder(new CreateOrderCommand(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "USD",
                List.of(new CreateOrderItemCommand(StubProductCatalog.COFFEE_ID, 1))
        ), UUID.randomUUID().toString()).order();
    }

    private PaymentResultEvent event(OrderResult order, String eventType, String status) {
        return new PaymentResultEvent(
                UUID.randomUUID(),
                eventType,
                UUID.randomUUID(),
                order.id(),
                order.customerId(),
                status,
                new BigDecimal("21.25"),
                "USD",
                "SUCCEEDED".equals(status) ? "gw_test" : null,
                "DECLINED".equals(status) || "FAILED".equals(status) ? "Payment declined" : null,
                Instant.now()
        );
    }

    private String orderStatus(UUID orderId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE id = ?",
                String.class,
                orderId
        );
    }

    private double openConflicts() {
        return meterRegistry.find("orders.payment.conflicts.open").gauge().value();
    }
}
