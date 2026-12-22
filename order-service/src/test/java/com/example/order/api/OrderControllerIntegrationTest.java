package com.example.order.api;

import com.example.order.TestcontainersConfiguration;
import com.example.order.catalog.StubProductCatalog;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest
class OrderControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void createOrderEndpointReturnsCreatedResponse() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 2
                    }
                  ]
                }
                """.formatted(customerId, paymentMethodId, productId);

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.paymentMethodId").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(42.5))
                .andExpect(jsonPath("$.items[0].productId").value(productId.toString()));
    }

    @Test
    void createOrderEndpointRejectsInvalidCurrency() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "US",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 1
                    }
                  ]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createOrderEndpointRejectsUnknownProduct() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 1
                    }
                  ]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void clientSuppliedNameAndPriceCannotOverrideCatalogData() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "productName": "Client-controlled name",
                      "quantity": 1,
                      "unitPrice": 0.01
                    }
                  ]
                }
                """.formatted(customerId, paymentMethodId, StubProductCatalog.COFFEE_ID);

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(21.25))
                .andExpect(jsonPath("$.items[0].productName").value("Coffee"))
                .andExpect(jsonPath("$.items[0].unitPrice").value(21.25));
    }

    @Test
    void rejectsOrderCurrencyNotSupportedByCatalogProduct() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "EUR",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 1
                    }
                  ]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), StubProductCatalog.COFFEE_ID);

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void createOrderEndpointRejectsMissingPaymentMethod() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 1
                    }
                  ]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getOrderEndpointReturnsCreatedOrder() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = StubProductCatalog.COFFEE_ID;
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {
                      "productId": "%s",
                      "quantity": 2
                    }
                  ]
                }
                """.formatted(customerId, paymentMethodId, productId);

        String responseBody = mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID orderId = UUID.fromString(jsonMapper.readTree(responseBody).get("id").asString());

        mockMvc.perform(get("/api/orders/{orderId}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId.toString()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.paymentMethodId").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(42.5))
                .andExpect(jsonPath("$.items[0].productId").value(productId.toString()))
                .andExpect(jsonPath("$.items[0].productName").value("Coffee"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    void getOrderEndpointReturnsNotFoundForUnknownId() throws Exception {
        mockMvc.perform(get("/api/orders/{orderId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void createOrderEndpointRejectsMissingIdempotencyKey() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {"productId": "%s", "quantity": 1}
                  ]
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), StubProductCatalog.COFFEE_ID);

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createOrderEndpointRejectsEmptyItems() throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": []
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID());

        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createOrderEndpointRejectsNonPositiveQuantity() throws Exception {
        for (int quantity : new int[]{0, -1}) {
            String request = """
                    {
                      "customerId": "%s",
                      "paymentMethodId": "%s",
                      "currency": "USD",
                      "items": [
                        {"productId": "%s", "quantity": %d}
                      ]
                    }
                    """.formatted(UUID.randomUUID(), UUID.randomUUID(),
                    StubProductCatalog.COFFEE_ID, quantity);

            mockMvc.perform(post("/api/orders")
                            .header("Idempotency-Key", UUID.randomUUID().toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(request))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void createOrderEndpointRejectsEmptyBody() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getOrderEndpointRejectsMalformedUuid() throws Exception {
        mockMvc.perform(get("/api/orders/not-a-uuid"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void listOrdersFiltersByCustomerAndStatusAndPaginates() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID otherCustomerId = UUID.randomUUID();
        createOrder(customerId, paymentMethodId);
        createOrder(customerId, paymentMethodId);
        createOrder(otherCustomerId, UUID.randomUUID());

        mockMvc.perform(get("/api/orders")
                        .param("customerId", customerId.toString())
                        .param("status", "PENDING")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.items[0].paymentMethodId").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].currency").value("USD"))
                .andExpect(jsonPath("$.items[0].totalAmount").value(21.25))
                .andExpect(jsonPath("$.items[0].items").doesNotExist());

        mockMvc.perform(get("/api/orders")
                        .param("customerId", customerId.toString())
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(1));

        mockMvc.perform(get("/api/orders")
                        .param("customerId", customerId.toString())
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void listOrdersRejectsInvalidFiltersAndPagination() throws Exception {
        mockMvc.perform(get("/api/orders").param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/orders").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/orders").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    private void createOrder(UUID customerId, UUID paymentMethodId) throws Exception {
        String request = """
                {
                  "customerId": "%s",
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [
                    {"productId": "%s", "quantity": 1}
                  ]
                }
                """.formatted(customerId, paymentMethodId, StubProductCatalog.COFFEE_ID);
        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated());
    }

}
