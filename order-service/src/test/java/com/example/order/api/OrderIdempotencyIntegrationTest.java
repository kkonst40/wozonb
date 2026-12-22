package com.example.order.api;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import com.example.order.application.CreateOrderCommand;
import com.example.order.application.CreateOrderItemCommand;
import com.example.order.application.OrderCreationResult;
import com.example.order.application.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = "app.outbox.poll-interval=1h")
class OrderIdempotencyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OrderService orderService;

    @Test
    void replayWithSamePayloadReturnsOkAndCreatesOneOrder() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();
        String request = request(customerId, paymentMethodId, productId, 1);

        String firstBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String secondBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                jsonMapper.readTree(firstBody).get("id").asString(),
                jsonMapper.readTree(secondBody).get("id").asString()
        );
        assertEquals(1, countOrders(customerId, key));
        assertEquals(1, countOutbox(customerId));
    }

    @Test
    void sameKeyWithDifferentPayloadReturnsConflict() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(customerId, paymentMethodId, productId, 1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(customerId, paymentMethodId, productId, 2)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_conflict"));

        assertEquals(1, countOrders(customerId, key));
    }

    @Test
    void sameKeyForDifferentCustomersCreatesBothOrders() throws Exception {
        UUID firstCustomer = UUID.randomUUID();
        UUID secondCustomer = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(firstCustomer, paymentMethodId, productId, 1)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request(secondCustomer, paymentMethodId, productId, 1)))
                .andExpect(status().isCreated());

        assertEquals(1, countOrders(firstCustomer, key));
        assertEquals(1, countOrders(secondCustomer, key));
    }

    @Test
    void blankAndOversizedKeysAreRejected() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String request = request(customerId, paymentMethodId, productId, 1);

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", "")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", "x".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
    }

    @Test
    void legacyOrderWithoutRequestHashCanBeReplayed() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();
        String request = request(customerId, paymentMethodId, productId, 1);

        String firstBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        jdbcTemplate.update(
                "UPDATE orders SET request_hash = NULL WHERE customer_id = ? AND idempotency_key = ?",
                customerId,
                key
        );

        String secondBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                jsonMapper.readTree(firstBody).get("id").asString(),
                jsonMapper.readTree(secondBody).get("id").asString()
        );
    }

    @Test
    void versionOneFingerprintReplaysByPersistedProductIdentity() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();
        String request = request(customerId, paymentMethodId, productId, 2);

        String firstBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        jdbcTemplate.update(
                "UPDATE orders SET request_hash_version = 1, request_hash = ? "
                        + "WHERE customer_id = ? AND idempotency_key = ?",
                "a".repeat(64),
                customerId,
                key
        );

        String replayedBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                jsonMapper.readTree(firstBody).get("id").asString(),
                jsonMapper.readTree(replayedBody).get("id").asString()
        );
    }

    @Test
    void concurrentRequestsCreateOneOrder() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String key = UUID.randomUUID().toString();
        CreateOrderCommand command = new CreateOrderCommand(
                customerId,
                paymentMethodId,
                "USD",
                List.of(new CreateOrderItemCommand(productId, 1))
        );

        int concurrency = 8;
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<OrderCreationResult>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < concurrency; index++) {
                futures.add(executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return orderService.createOrder(command, key);
                }));
            }
            start.countDown();

            int created = 0;
            int replayed = 0;
            for (Future<OrderCreationResult> future : futures) {
                OrderCreationResult result = future.get(20, TimeUnit.SECONDS);
                if (result.replayed()) {
                    replayed++;
                } else {
                    created++;
                }
            }
            assertEquals(1, created);
            assertEquals(concurrency - 1, replayed);
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, countOrders(customerId, key));
        assertEquals(1, countOutbox(customerId));
    }

    private String request(UUID customerId, UUID paymentMethodId, UUID productId, int quantity) {
        return """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": %d
                    }
                  ]
                }
                """.formatted(customerId, paymentMethodId, productId, quantity);
    }

    private int countOrders(UUID customerId, String key) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE customer_id = ? AND idempotency_key = ?",
                Integer.class,
                customerId,
                key
        );
    }

    private int countOutbox(UUID customerId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id IN "
                        + "(SELECT id FROM orders WHERE customer_id = ?)",
                Integer.class,
                customerId
        );
    }
}
