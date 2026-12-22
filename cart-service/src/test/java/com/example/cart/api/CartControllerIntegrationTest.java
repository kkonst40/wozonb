package com.example.cart.api;

import com.example.cart.TestcontainersConfiguration;
import com.example.cart.application.AddCartItemCommand;
import com.example.cart.application.CartService;
import com.example.cart.application.SetCartItemCommand;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CartControllerIntegrationTest {

    private static final String AUTH = "Bearer local-dev-token";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private CartService cartService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void rejectsMissingOrInvalidAuthorization() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        expectUnauthorized(get("/v1/customers/{customerId}/cart", customerId));
        expectUnauthorized(get("/v1/customers/{customerId}/cart", customerId)
                .header("Authorization", "Bearer wrong-token"));
        expectUnauthorized(post("/v1/customers/{customerId}/cart/items", customerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"productId":"%s","quantity":1,"currency":"USD"}
                        """.formatted(productId)));
        expectUnauthorized(put("/v1/customers/{customerId}/cart/items/{productId}",
                customerId, productId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"quantity":1,"currency":"USD"}
                        """));
        expectUnauthorized(delete("/v1/customers/{customerId}/cart/items/{productId}",
                customerId, productId));
        expectUnauthorized(delete("/v1/customers/{customerId}/cart", customerId));
        expectUnauthorized(post("/v1/customers/{customerId}/cart/merge", customerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"USD","items":[{"productId":"%s","quantity":1}]}
                        """.formatted(productId)));
    }

    private void expectUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void managesCartLifecycle() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID coffee = UUID.randomUUID();
        UUID tea = UUID.randomUUID();

        mockMvc.perform(get("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2,"currency":"USD"}
                                """.formatted(coffee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(coffee.toString()))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.totalQuantity").value(2))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(coffee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(3))
                .andExpect(jsonPath("$.totalQuantity").value(3));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":4,"currency":"USD"}
                                """.formatted(tea)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalQuantity").value(7));

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}", customerId, coffee)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":5,"currency":"USD"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuantity").value(9));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}", customerId, tea)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(coffee.toString()))
                .andExpect(jsonPath("$.items[0].quantity").value(5))
                .andExpect(jsonPath("$.totalQuantity").value(5));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}", customerId, tea)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void isolatesCartsByCustomerAndRemovesEmptyCartRow() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID product = UUID.randomUUID();

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", first)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());

        mockMvc.perform(get("/v1/customers/{customerId}/cart", second)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}", first, product)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM carts WHERE customer_id = ?",
                Integer.class,
                first
        );
        assertEquals(0, rows);
    }

    @Test
    void removingFromAbsentCartReturnsCanonicalEmpty() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, productId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.items.length()").value(0));

        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM carts WHERE customer_id = ?",
                Integer.class,
                customerId
        );
        assertEquals(0, rows);
    }

    @Test
    void mutationMetricsCountOnlyActualChanges() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        UUID missingProduct = UUID.randomUUID();

        double addBefore = metricCount("add");
        double removeBefore = metricCount("remove");
        double setBefore = metricCount("set");
        double clearBefore = metricCount("clear");

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, missingProduct)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk());
        assertEquals(removeBefore, metricCount("remove"), 0.0);
        assertEquals(clearBefore, metricCount("clear"), 0.0);

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());
        assertEquals(addBefore + 1.0, metricCount("add"), 0.0);

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, missingProduct)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        assertEquals(removeBefore, metricCount("remove"), 0.0);

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, product)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":2,"currency":"USD"}
                                """))
                .andExpect(status().isOk());
        assertEquals(setBefore, metricCount("set"), 0.0);

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, product)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        assertEquals(removeBefore + 1.0, metricCount("remove"), 0.0);

        mockMvc.perform(delete("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, product)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk());
        assertEquals(removeBefore + 1.0, metricCount("remove"), 0.0);

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk());
        assertEquals(clearBefore + 1.0, metricCount("clear"), 0.0);

        mockMvc.perform(delete("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk());
        assertEquals(clearBefore + 1.0, metricCount("clear"), 0.0);
    }

    @Test
    void mergeUsesMaximumQuantitiesAndIsIdempotent() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2,"currency":"USD"}
                                """.formatted(first)))
                .andExpect(status().isOk());

        String mergeBody = """
                {
                  "currency": "USD",
                  "items": [
                    {"productId": "%s", "quantity": 4},
                    {"productId": "%s", "quantity": 3},
                    {"productId": "%s", "quantity": 7},
                    {"productId": "%s", "quantity": 2}
                  ]
                }
                """.formatted(first, second, third, third);
        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.totalQuantity").value(14));

        JsonNode firstMerge = cartResponse(customerId);
        assertEquals(4, quantityOf(firstMerge, first));
        assertEquals(3, quantityOf(firstMerge, second));
        assertEquals(7, quantityOf(firstMerge, third));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mergeBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuantity").value(14));

        JsonNode secondMerge = cartResponse(customerId);
        assertEquals(4, quantityOf(secondMerge, first));
        assertEquals(3, quantityOf(secondMerge, second));
        assertEquals(7, quantityOf(secondMerge, third));
    }

    @Test
    void repeatedSetAndMergeWithoutChangesKeepUpdatedAtAndMetrics() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());

        String updatedAt = cartResponse(customerId).get("updatedAt").asString();
        double setCount = metricCount("set");
        double mergeCount = metricCount("merge");

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}", customerId, product)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":2,"currency":"USD"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.totalQuantity").value(2))
                .andExpect(jsonPath("$.updatedAt").value(updatedAt));
        assertEquals(setCount, metricCount("set"), 0.0);

        String noOpMerge = """
                {
                  "currency": "USD",
                  "items": [
                    {"productId": "%s", "quantity": 1},
                    {"productId": "%s", "quantity": 2}
                  ]
                }
                """.formatted(product, product);
        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(noOpMerge))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalQuantity").value(2))
                .andExpect(jsonPath("$.updatedAt").value(updatedAt));
        assertEquals(mergeCount, metricCount("merge"), 0.0);
        assertEquals(updatedAt, cartResponse(customerId).get("updatedAt").asString());

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}", customerId, product)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":3,"currency":"USD"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuantity").value(3));
        assertEquals(setCount + 1.0, metricCount("set"), 0.0);

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"USD","items":[{"productId":"%s","quantity":7}]}
                                """.formatted(product)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuantity").value(7));
        assertEquals(mergeCount + 1.0, metricCount("merge"), 0.0);
    }

    @Test
    void returnsCanonicalEmptyCartWhenNoItemRowsRemain() throws Exception {
        UUID customerId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO carts (customer_id, currency)
                VALUES (?, 'USD')
                """, customerId);

        mockMvc.perform(get("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));
    }

    @Test
    void rejectsValidationAndDomainConflicts() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        UUID otherProduct = UUID.randomUUID();

        mockMvc.perform(get("/v1/customers/not-a-uuid/cart")
                        .header("Authorization", AUTH))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":0,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"usd"}
                                """.formatted(product)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":999,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_quantity_exceeded"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"EUR"}
                                """.formatted(otherProduct)))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("cart_currency_conflict"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"EUR","items":[{"productId":"%s","quantity":1}]}
                                """.formatted(otherProduct)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_currency_conflict"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"USD","items":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}", customerId, product)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":1000,"currency":"USD"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void mergeRejectsInvalidRequestBodies() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();

        StringBuilder tooManyItems = new StringBuilder("{\"currency\":\"USD\",\"items\":[");
        for (int i = 0; i <= CartService.MAX_ITEMS; i++) {
            if (i > 0) {
                tooManyItems.append(',');
            }
            tooManyItems.append("{\"productId\":\"")
                    .append(UUID.randomUUID())
                    .append("\",\"quantity\":1}");
        }
        tooManyItems.append("]}");

        expectValidationError(post("/v1/customers/{customerId}/cart/merge", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(tooManyItems.toString()));
        expectValidationError(post("/v1/customers/{customerId}/cart/merge", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"USD","items":[{"productId":"%s","quantity":0}]}
                        """.formatted(product)));
        expectValidationError(post("/v1/customers/{customerId}/cart/merge", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"USD","items":[{"productId":"%s","quantity":1000}]}
                        """.formatted(product)));
        expectValidationError(post("/v1/customers/{customerId}/cart/merge", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"USD","items":[{"quantity":1}]}
                        """));
        expectValidationError(post("/v1/customers/{customerId}/cart/merge", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"currency":"USD","items":[
                        """));
        expectValidationError(post("/v1/customers/{customerId}/cart/items", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"quantity":1,"currency":"USD"}
                        """));
        expectValidationError(put("/v1/customers/{customerId}/cart/items/not-a-uuid",
                customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"quantity":1,"currency":"USD"}
                        """));
        expectValidationError(post("/v1/customers/{customerId}/cart/items", customerId)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("not json"));
    }

    private void expectValidationError(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void enforcesCartItemLimit() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID existingProduct = UUID.randomUUID();
        cartService.addItem(
                customerId,
                new AddCartItemCommand(existingProduct, 1, "USD")
        );
        for (int i = 1; i < CartService.MAX_ITEMS; i++) {
            cartService.addItem(
                    customerId,
                    new AddCartItemCommand(UUID.randomUUID(), 1, "USD")
            );
        }

        UUID newProduct = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(newProduct)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_item_limit_exceeded"));

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, newProduct)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":1,"currency":"USD"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_item_limit_exceeded"));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "currency": "USD",
                                  "items": [
                                    {"productId": "%s", "quantity": 2},
                                    {"productId": "%s", "quantity": 1}
                                  ]
                                }
                                """.formatted(existingProduct, newProduct)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_item_limit_exceeded"));

        JsonNode unchanged = cartResponse(customerId);
        assertEquals(CartService.MAX_ITEMS, unchanged.get("items").size());
        assertEquals(1, quantityOf(unchanged, existingProduct));

        mockMvc.perform(put("/v1/customers/{customerId}/cart/items/{productId}",
                        customerId, existingProduct)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":3,"currency":"USD"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(CartService.MAX_ITEMS));
        assertEquals(3, quantityOf(cartResponse(customerId), existingProduct));

        mockMvc.perform(post("/v1/customers/{customerId}/cart/merge", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currency":"USD","items":[{"productId":"%s","quantity":5}]}
                                """.formatted(existingProduct)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(CartService.MAX_ITEMS));
        assertEquals(5, quantityOf(cartResponse(customerId), existingProduct));
    }

    @Test
    void concurrentAddsToSameProductAreSerialized() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<Boolean>> futures = new ArrayList<>();

        try {
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    cartService.addItem(customerId, new AddCartItemCommand(product, 1, "USD"));
                    return true;
                }));
            }
            start.countDown();
            for (Future<Boolean> future : futures) {
                assertTrue(future.get(10, TimeUnit.SECONDS));
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(2, cartService.getCart(customerId).items().getFirst().quantity());
    }

    @Test
    void cleansUpOnlyExpiredCarts() throws Exception {
        UUID expiredCustomer = UUID.randomUUID();
        UUID activeCustomer = UUID.randomUUID();
        UUID product = UUID.randomUUID();

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", expiredCustomer)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", activeCustomer)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());

        jdbcTemplate.update("""
                UPDATE carts
                SET updated_at = CURRENT_TIMESTAMP - INTERVAL '31 days'
                WHERE customer_id = ?
                """, expiredCustomer);

        double expiredBefore = expiredMetricCount();
        int deleted = cartService.cleanupExpired(Duration.ofDays(30), 50);
        assertTrue(deleted >= 1);
        assertEquals(expiredBefore + deleted, expiredMetricCount(), 0.0);

        assertEquals(0, cartService.getCart(expiredCustomer).items().size());
        assertEquals(1, cartService.getCart(activeCustomer).items().size());
        mockMvc.perform(get("/v1/customers/{customerId}/cart", expiredCustomer)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));
    }

    @Test
    void concurrentCleanupDoesNotDeleteCartUpdatedInParallel() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID product = UUID.randomUUID();

        mockMvc.perform(post("/v1/customers/{customerId}/cart/items", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1,"currency":"USD"}
                                """.formatted(product)))
                .andExpect(status().isOk());
        jdbcTemplate.update("""
                UPDATE carts
                SET updated_at = CURRENT_TIMESTAMP - INTERVAL '31 days'
                WHERE customer_id = ?
                """, customerId);

        CountDownLatch updated = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        double expiredBefore = expiredMetricCount();
        try {
            TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
            Future<?> updateFuture = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                cartService.setItem(customerId, product, new SetCartItemCommand(5, "USD"));
                updated.countDown();
                await(commit);
            }));
            assertTrue(updated.await(10, TimeUnit.SECONDS));

            Future<Integer> cleanupFuture = executor.submit(
                    () -> cartService.cleanupExpired(Duration.ofDays(30), 50)
            );
            waitForCleanupAttempt(cleanupFuture);
            commit.countDown();

            updateFuture.get(10, TimeUnit.SECONDS);
            assertEquals(0, cleanupFuture.get(10, TimeUnit.SECONDS));
            assertEquals(expiredBefore, expiredMetricCount(), 0.0);
        } finally {
            commit.countDown();
            executor.shutdownNow();
        }

        var cart = cartService.getCart(customerId);
        assertEquals(1, cart.items().size());
        assertEquals(5, cart.items().getFirst().quantity());
    }

    private void waitForCleanupAttempt(Future<Integer> cleanup) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            if (cleanup.isDone() || hasBlockedCleanupQuery()) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Cleanup did not start or complete in time");
    }

    private boolean hasBlockedCleanupQuery() {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM pg_stat_activity
                WHERE datname = current_database()
                  AND state = 'active'
                  AND query ILIKE '%DELETE FROM carts%'
                  AND wait_event_type = 'Lock'
                """, Integer.class);
        return count != null && count > 0;
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for concurrent transaction");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for concurrent transaction", exception);
        }
    }

    private double metricCount(String action) {
        Counter counter = meterRegistry.find("carts.items.changed")
                .tag("action", action)
                .counter();
        return counter == null ? 0.0 : counter.count();
    }

    private double expiredMetricCount() {
        Counter counter = meterRegistry.find("carts.expired").counter();
        return counter == null ? 0.0 : counter.count();
    }

    private JsonNode cartResponse(UUID customerId) throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/customers/{customerId}/cart", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andReturn();
        return jsonMapper.readTree(result.getResponse().getContentAsString());
    }

    private int quantityOf(JsonNode cart, UUID productId) {
        for (JsonNode item : cart.get("items")) {
            if (item.get("productId").asString().equals(productId.toString())) {
                return item.get("quantity").asInt();
            }
        }
        throw new AssertionError("Product not found in cart: " + productId);
    }
}

