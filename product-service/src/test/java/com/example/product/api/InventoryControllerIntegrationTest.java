package com.example.product.api;

import com.example.product.TestcontainersConfiguration;
import com.example.product.application.StockExpiryScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class InventoryControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StockExpiryScheduler stockExpiryScheduler;

    @Test
    void reservesConfirmsAndReleasesStockIdempotently() throws Exception {
        UUID productId = createProduct(10, 3);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":2}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));

        mockMvc.perform(get("/api/products/{productId}/stock", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(10))
                .andExpect(jsonPath("$.reserved").value(2))
                .andExpect(jsonPath("$.available").value(8));

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":2}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/confirm", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(get("/api/products/{productId}/stock", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(8))
                .andExpect(jsonPath("$.reserved").value(0))
                .andExpect(jsonPath("$.available").value(8));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/confirm", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        UUID releasedOrderId = UUID.randomUUID();
        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(releasedOrderId, productId)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/inventory/reservations/{orderId}/release", releasedOrderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));

        mockMvc.perform(get("/api/products/{productId}/stock", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(8))
                .andExpect(jsonPath("$.reserved").value(0))
                .andExpect(jsonPath("$.available").value(8));
    }

    @Test
    void rejectsInsufficientStockWithoutChangingReservation() throws Exception {
        UUID productId = createProduct(2, null);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":3}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("insufficient_stock"))
                .andExpect(jsonPath("$.items[0].productId").value(productId.toString()))
                .andExpect(jsonPath("$.items[0].requested").value(3))
                .andExpect(jsonPath("$.items[0].available").value(2));

        mockMvc.perform(get("/api/inventory/reservations/{orderId}", orderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("reservation_not_found"));
    }

    @Test
    void rejectsReusingOrderIdWithDifferentItems() throws Exception {
        UUID productId = createProduct(10, null);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":2}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("reservation_conflict"));
    }

    @Test
    void setsAdjustsAndReplaysStock() throws Exception {
        UUID productId = createProduct(10, 5);

        mockMvc.perform(put("/api/products/{productId}/stock", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":4,"reason":"Stocktake","stockVersion":0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(4))
                .andExpect(jsonPath("$.lowStock").value(true))
                .andExpect(jsonPath("$.stockVersion").value(1));

        mockMvc.perform(put("/api/products/{productId}/stock", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":3,"reason":"Stale","stockVersion":0}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("stock_version_conflict"))
                .andExpect(jsonPath("$.currentStockVersion").value(1));

        String adjustment = """
                {"delta":6,"type":"RESTOCK","reason":"Delivery"}
                """;
        mockMvc.perform(post("/api/products/{productId}/stock/adjustments", productId)
                        .header("Idempotency-Key", "adjust-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(10))
                .andExpect(jsonPath("$.available").value(10));

        mockMvc.perform(post("/api/products/{productId}/stock/adjustments", productId)
                        .header("Idempotency-Key", "adjust-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(adjustment))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(10));

        mockMvc.perform(post("/api/products/{productId}/stock/adjustments", productId)
                        .header("Idempotency-Key", "adjust-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":1,"type":"RESTOCK","reason":"Different"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));
    }

    @Test
    void requiresIdempotencyKeyForAdjustments() throws Exception {
        UUID productId = createProduct(10, null);

        mockMvc.perform(post("/api/products/{productId}/stock/adjustments", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":1,"type":"RESTOCK","reason":"Delivery"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
    }

    @Test
    void rejectsStockBelowReserved() throws Exception {
        UUID productId = createProduct(5, null);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":4}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/products/{productId}/stock", productId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":3,"reason":"Stocktake","stockVersion":1}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("stock_below_reserved"))
                .andExpect(jsonPath("$.reserved").value(4));
    }

    @Test
    void aggregatesDuplicateProductIdsAndRejectsUnavailableOrUnknownProducts() throws Exception {
        UUID productId = createProduct(5, null);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[
                                  {"productId":"%s","quantity":1},
                                  {"productId":"%s","quantity":2}
                                ]}
                                """.formatted(orderId, productId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].quantity").value(3));

        mockMvc.perform(get("/api/products/{productId}/stock", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(5))
                .andExpect(jsonPath("$.reserved").value(3))
                .andExpect(jsonPath("$.available").value(2));

        mockMvc.perform(delete("/api/products/{productId}", productId))
                .andExpect(status().isNoContent());

        UUID inactiveOrderId = UUID.randomUUID();
        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(inactiveOrderId, productId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("product_not_available"))
                .andExpect(jsonPath("$.productId").value(productId.toString()));
        mockMvc.perform(get("/api/inventory/reservations/{orderId}", inactiveOrderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("reservation_not_found"));

        UUID unknownOrderId = UUID.randomUUID();
        UUID unknownProductId = UUID.randomUUID();
        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(unknownOrderId, unknownProductId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        mockMvc.perform(get("/api/inventory/reservations/{orderId}", unknownOrderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("reservation_not_found"));
    }

    @Test
    void rejectsConflictingStateTransitionsAndRepeatsReleaseIdempotently() throws Exception {
        UUID productId = createProduct(10, null);
        UUID confirmedOrderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":2}]}
                                """.formatted(confirmedOrderId, productId)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/inventory/reservations/{orderId}/confirm", confirmedOrderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/release", confirmedOrderId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("reservation_conflict"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        UUID releasedOrderId = UUID.randomUUID();
        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(releasedOrderId, productId)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/inventory/reservations/{orderId}/release", releasedOrderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));
        mockMvc.perform(post("/api/inventory/reservations/{orderId}/release", releasedOrderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELEASED"));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/confirm", releasedOrderId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("reservation_conflict"))
                .andExpect(jsonPath("$.status").value("RELEASED"));
    }

    @Test
    void expiresReservationAndRejectsDirectConfirmation() throws Exception {
        UUID productId = createProduct(5, null);
        UUID orderId = UUID.randomUUID();

        mockMvc.perform(post("/api/inventory/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"orderId":"%s","items":[{"productId":"%s","quantity":2}]}
                                """.formatted(orderId, productId)))
                .andExpect(status().isCreated());

        jdbcTemplate.update(
                "UPDATE stock_reservations SET expires_at = now() - interval '1 minute' WHERE order_id = ?",
                orderId
        );
        stockExpiryScheduler.expireReservations();

        mockMvc.perform(get("/api/inventory/reservations/{orderId}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/confirm", orderId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("reservation_expired"));

        mockMvc.perform(post("/api/inventory/reservations/{orderId}/release", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
    }

    private UUID createProduct(int initialQuantity, Integer lowStockThreshold) throws Exception {
        String sku = "INV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String body = """
                {
                  "sku": "%s",
                  "sellerId": "%s",
                  "name": "Inventory test product",
                  "unitPrice": 10.00,
                  "currency": "USD",
                  "initialQuantity": %d,
                  "lowStockThreshold": %s
                }
                """.formatted(
                sku,
                UUID.randomUUID(),
                initialQuantity,
                lowStockThreshold == null ? "null" : lowStockThreshold
        );
        MvcResult result = mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode created = jsonMapper.readTree(result.getResponse().getContentAsString());
        return UUID.fromString(created.get("id").asString());
    }
}
