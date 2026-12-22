package com.example.order.api;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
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

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class SellerOrderControllerIntegrationTest {

    private static final String USD = "USD";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void snapshotsSellerIdIntoOrderItemsOnCreate() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        MvcResult result = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [
                                    {"productId": "%s", "quantity": 2},
                                    {"productId": "%s", "quantity": 1}
                                  ]
                                }
                                """.formatted(
                                customerId,
                                paymentMethodId,
                                StubProductCatalog.COFFEE_ID,
                                StubProductCatalog.TEA_ID
                        )))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode order = jsonMapper.readTree(result.getResponse().getContentAsString());
        UUID orderId = UUID.fromString(order.get("id").asString());

        assertEquals(
                StubProductCatalog.COFFEE_SELLER_ID,
                jdbcTemplate.queryForObject(
                        "SELECT seller_id FROM order_items WHERE order_id = ? AND line_number = 1",
                        UUID.class,
                        orderId
                )
        );
        assertEquals(
                StubProductCatalog.TEA_SELLER_ID,
                jdbcTemplate.queryForObject(
                        "SELECT seller_id FROM order_items WHERE order_id = ? AND line_number = 2",
                        UUID.class,
                        orderId
                )
        );

        MvcResult list = mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", StubProductCatalog.COFFEE_SELLER_ID.toString())
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode page = jsonMapper.readTree(list.getResponse().getContentAsString());
        JsonNode found = null;
        for (JsonNode item : page.get("items")) {
            if (orderId.toString().equals(item.get("orderId").asString())) {
                found = item;
                break;
            }
        }
        assertNotNull(found);
        assertEquals(0, new BigDecimal("42.50").compareTo(found.get("sellerTotalAmount").decimalValue()));
        assertEquals(1, found.get("itemCount").asInt());
        assertEquals(2, found.get("totalQuantity").asLong());
    }

    @Test
    void listsSellerOrdersAndComputesSellerScopedRevenue() throws Exception {
        UUID sellerA = UUID.randomUUID();
        UUID sellerB = UUID.randomUUID();
        UUID sellerC = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        UUID orderConfirmed = insertOrder(customerId, "CONFIRMED", new BigDecimal("51.00"),
                Instant.now().minusSeconds(60));
        insertItem(orderConfirmed, 1, sellerA, "Coffee", 2, new BigDecimal("21.25"));
        insertItem(orderConfirmed, 2, sellerB, "Tea", 1, new BigDecimal("8.50"));

        UUID orderPending = insertOrder(customerId, "PENDING", new BigDecimal("21.25"),
                Instant.now().minusSeconds(30));
        insertItem(orderPending, 1, sellerA, "Coffee", 1, new BigDecimal("21.25"));

        UUID orderCancelled = insertOrder(customerId, "CANCELLED", new BigDecimal("21.25"),
                Instant.now().minusSeconds(10));
        insertItem(orderCancelled, 1, sellerA, "Coffee", 1, new BigDecimal("21.25"));

        UUID orderOtherSeller = insertOrder(customerId, "CONFIRMED", new BigDecimal("25.50"),
                Instant.now().minusSeconds(20));
        insertItem(orderOtherSeller, 1, sellerC, "Tea", 3, new BigDecimal("8.50"));

        MvcResult list = mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", sellerA.toString())
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].orderId").value(orderCancelled.toString()))
                .andExpect(jsonPath("$.items[1].orderId").value(orderPending.toString()))
                .andExpect(jsonPath("$.items[2].orderId").value(orderConfirmed.toString()))
                .andExpect(jsonPath("$.items[2].sellerTotalAmount").value(42.50))
                .andReturn();
        assertTrue(list.getResponse().getContentAsString().contains("\"itemCount\":1"));

        mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", sellerA.toString())
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(orderConfirmed.toString()))
                .andExpect(jsonPath("$.items[0].sellerTotalAmount").value(42.50));

        mockMvc.perform(get("/api/seller/orders/{orderId}", orderConfirmed)
                        .param("sellerId", sellerA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(orderConfirmed.toString()))
                .andExpect(jsonPath("$.sellerTotalAmount").value(42.50))
                .andExpect(jsonPath("$.itemCount").value(1))
                .andExpect(jsonPath("$.totalQuantity").value(2))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productName").value("Coffee"))
                .andExpect(jsonPath("$.items[0].lineTotal").value(42.50));

        mockMvc.perform(get("/api/seller/orders/{orderId}", orderConfirmed)
                        .param("sellerId", sellerB.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerTotalAmount").value(8.50))
                .andExpect(jsonPath("$.items[0].productName").value("Tea"));

        mockMvc.perform(get("/api/seller/orders/{orderId}", orderConfirmed)
                        .param("sellerId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("order_not_found"));

        mockMvc.perform(get("/api/seller/orders/{orderId}", UUID.randomUUID())
                        .param("sellerId", sellerA.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("order_not_found"));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", sellerA.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].currency").value(USD))
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(42.50))
                .andExpect(jsonPath("$.items[0].confirmedOrders").value(1))
                .andExpect(jsonPath("$.items[0].pendingAmount").value(21.25))
                .andExpect(jsonPath("$.items[0].pendingOrders").value(1))
                .andExpect(jsonPath("$.items[0].cancelledOrders").value(1));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", sellerB.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(8.50))
                .andExpect(jsonPath("$.items[0].confirmedOrders").value(1))
                .andExpect(jsonPath("$.items[0].pendingAmount").value(0.00))
                .andExpect(jsonPath("$.items[0].pendingOrders").value(0))
                .andExpect(jsonPath("$.items[0].cancelledOrders").value(0));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", sellerC.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(25.50))
                .andExpect(jsonPath("$.items[0].confirmedOrders").value(1));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(get("/api/seller/orders"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", sellerA.toString())
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void excludesLegacyItemsWithoutSellerIdFromSellerReads() throws Exception {
        UUID seller = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID orderId = insertOrder(customerId, "CONFIRMED", new BigDecimal("26.25"),
                Instant.now().minusSeconds(15));
        insertItem(orderId, 1, seller, "Coffee", 1, new BigDecimal("21.25"));
        insertItem(orderId, 2, null, "Legacy item", 5, new BigDecimal("1.00"));

        mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", seller.toString())
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].itemCount").value(1))
                .andExpect(jsonPath("$.items[0].totalQuantity").value(1))
                .andExpect(jsonPath("$.items[0].sellerTotalAmount").value(21.25));

        mockMvc.perform(get("/api/seller/orders/{orderId}", orderId)
                        .param("sellerId", seller.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itemCount").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productName").value("Coffee"))
                .andExpect(jsonPath("$.sellerTotalAmount").value(21.25));

        UUID unrelatedSeller = UUID.randomUUID();
        mockMvc.perform(get("/api/seller/orders/{orderId}", orderId)
                        .param("sellerId", unrelatedSeller.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("order_not_found"));

        mockMvc.perform(get("/api/seller/orders")
                        .param("sellerId", unrelatedSeller.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", seller.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(21.25))
                .andExpect(jsonPath("$.items[0].confirmedOrders").value(1));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", unrelatedSeller.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void returnsRevenuePerCurrencyForSeller() throws Exception {
        UUID seller = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();

        UUID usdConfirmed = insertOrder(customerId, "CONFIRMED", new BigDecimal("21.25"),
                Instant.now().minusSeconds(40));
        insertItem(usdConfirmed, 1, seller, "Coffee", 1, new BigDecimal("21.25"));

        UUID eurConfirmed = insertOrder(customerId, "CONFIRMED", "EUR", new BigDecimal("10.00"),
                Instant.now().minusSeconds(30));
        insertItem(eurConfirmed, 1, seller, "Tea", 1, new BigDecimal("10.00"));

        UUID eurPending = insertOrder(customerId, "PENDING", "EUR", new BigDecimal("7.50"),
                Instant.now().minusSeconds(20));
        insertItem(eurPending, 1, seller, "Mug", 1, new BigDecimal("7.50"));

        UUID eurCancelled = insertOrder(customerId, "CANCELLED", "EUR", new BigDecimal("5.00"),
                Instant.now().minusSeconds(10));
        insertItem(eurCancelled, 1, seller, "Mug", 1, new BigDecimal("5.00"));

        mockMvc.perform(get("/api/seller/revenue")
                        .param("sellerId", seller.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].currency").value("EUR"))
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(10.00))
                .andExpect(jsonPath("$.items[0].confirmedOrders").value(1))
                .andExpect(jsonPath("$.items[0].pendingAmount").value(7.50))
                .andExpect(jsonPath("$.items[0].pendingOrders").value(1))
                .andExpect(jsonPath("$.items[0].cancelledOrders").value(1))
                .andExpect(jsonPath("$.items[1].currency").value("USD"))
                .andExpect(jsonPath("$.items[1].confirmedRevenue").value(21.25))
                .andExpect(jsonPath("$.items[1].confirmedOrders").value(1))
                .andExpect(jsonPath("$.items[1].pendingAmount").value(0.00))
                .andExpect(jsonPath("$.items[1].pendingOrders").value(0))
                .andExpect(jsonPath("$.items[1].cancelledOrders").value(0));
    }

    private UUID insertOrder(UUID customerId, String status, BigDecimal total, Instant createdAt) {
        return insertOrder(customerId, status, USD, total, createdAt);
    }

    private UUID insertOrder(
            UUID customerId,
            String status,
            String currency,
            BigDecimal total,
            Instant createdAt
    ) {
        UUID orderId = UUID.randomUUID();
        Timestamp timestamp = Timestamp.from(createdAt);
        jdbcTemplate.update(
                """
                INSERT INTO orders (
                    id, customer_id, status, currency, total_amount, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                orderId,
                customerId,
                status,
                currency,
                total,
                timestamp,
                timestamp
        );
        return orderId;
    }

    private void insertItem(
            UUID orderId,
            int lineNumber,
            UUID sellerId,
            String productName,
            int quantity,
            BigDecimal unitPrice
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO order_items (
                    order_id, line_number, seller_id, product_id, product_name, quantity, unit_price
                ) VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                ps -> {
                    ps.setObject(1, orderId);
                    ps.setInt(2, lineNumber);
                    if (sellerId == null) {
                        ps.setNull(3, Types.OTHER);
                    } else {
                        ps.setObject(3, sellerId);
                    }
                    ps.setObject(4, UUID.randomUUID());
                    ps.setString(5, productName);
                    ps.setInt(6, quantity);
                    ps.setBigDecimal(7, unitPrice);
                }
        );
    }
}
