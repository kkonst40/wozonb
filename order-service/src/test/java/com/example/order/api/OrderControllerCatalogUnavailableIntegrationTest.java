package com.example.order.api;

import com.example.order.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.catalog.mode=http",
        "app.catalog.base-url=http://127.0.0.1:1",
        "app.catalog.connect-timeout=100ms",
        "app.catalog.request-timeout=100ms",
        "app.outbox.poll-interval=1h"
})
class OrderControllerCatalogUnavailableIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void returnsServiceUnavailableWhenCatalogIsUnreachable() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [
                                    {
                                      "productId": "44444444-4444-4444-4444-444444444444",
                                      "quantity": 1
                                    }
                                  ]
                                }
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.code").value("catalog_unavailable"));
    }
}
