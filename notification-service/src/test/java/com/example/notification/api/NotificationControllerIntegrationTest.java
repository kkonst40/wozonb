package com.example.notification.api;

import com.example.notification.TestcontainersConfiguration;
import com.example.notification.application.OrderCreatedHandler;
import com.example.notification.application.PaymentResultHandler;
import com.example.notification.messaging.NotificationEventFixtures;
import com.example.notification.messaging.contract.OrderEvent;
import com.example.notification.messaging.contract.PaymentResultEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class NotificationControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrderCreatedHandler orderCreatedHandler;

    @Autowired
    private PaymentResultHandler paymentResultHandler;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void listsNotificationsByOrderId() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        orderCreatedHandler.handle(jsonMapper.readValue(message, OrderEvent.class), message);

        mockMvc.perform(get("/api/notifications").param("orderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.items[0].type").value("ORDER_CREATED"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].readAt").isEmpty());
    }

    @Test
    void returnsNotFoundForUnknownNotification() throws Exception {
        UUID notificationId = UUID.randomUUID();
        mockMvc.perform(get("/api/notifications/{notificationId}", notificationId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("Notification not found: " + notificationId))
                .andExpect(jsonPath("$.code").doesNotExist());
    }

    @Test
    void returnsSingleNotificationById() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(eventId, orderId, customerId);
        orderCreatedHandler.handle(jsonMapper.readValue(message, OrderEvent.class), message);

        String response = mockMvc.perform(get("/api/notifications")
                        .param("orderId", orderId.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String notificationId = jsonMapper.readTree(response).get("items").get(0).get("id").asString();

        mockMvc.perform(get("/api/notifications/{notificationId}", notificationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(notificationId))
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.paymentId").isEmpty())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.channel").value("EMAIL"))
                .andExpect(jsonPath("$.type").value("ORDER_CREATED"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.attemptCount").value(0))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.acceptedAt").isEmpty())
                .andExpect(jsonPath("$.sentAt").isEmpty())
                .andExpect(jsonPath("$.readAt").isEmpty());
    }

    @Test
    void listsRecentNotificationsWithoutOrderId() throws Exception {
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String message = NotificationEventFixtures.orderCreatedMessage(
                eventId,
                orderId,
                UUID.randomUUID()
        );
        orderCreatedHandler.handle(jsonMapper.readValue(message, OrderEvent.class), message);

        mockMvc.perform(get("/api/notifications").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.orderId == '" + orderId + "')]").exists());
    }

    @Test
    void returnsEmptyPageForUnknownOrderId() throws Exception {
        mockMvc.perform(get("/api/notifications")
                        .param("orderId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void filtersByCustomerAndMarksNotificationsRead() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID firstOrderId = UUID.randomUUID();
        UUID secondOrderId = UUID.randomUUID();
        String firstMessage = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                firstOrderId,
                customerId
        );
        String secondMessage = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                secondOrderId,
                customerId
        );
        orderCreatedHandler.handle(jsonMapper.readValue(firstMessage, OrderEvent.class), firstMessage);
        orderCreatedHandler.handle(jsonMapper.readValue(secondMessage, OrderEvent.class), secondMessage);

        String response = mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("unread", "true")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andReturn().getResponse().getContentAsString();
        String notificationId = jsonMapper.readTree(response).get("items").get(0).get("id").asString();

        String marked = mockMvc.perform(post("/api/notifications/{notificationId}/read", notificationId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(notificationId))
                .andExpect(jsonPath("$.readAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String readAt = jsonMapper.readTree(marked).get("readAt").asString();

        mockMvc.perform(post("/api/notifications/{notificationId}/read", notificationId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(notificationId))
                .andExpect(jsonPath("$.readAt").value(readAt));

        mockMvc.perform(post("/api/notifications/{notificationId}/read", notificationId)
                        .param("customerId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/notifications/{notificationId}/read", UUID.randomUUID())
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("unread", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(notificationId));

        mockMvc.perform(post("/api/notifications/read-all")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(1));

        mockMvc.perform(post("/api/notifications/read-all")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(0));

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("unread", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void listsNotificationsNewestFirstAndPaginates() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID oldestOrderId = UUID.randomUUID();
        UUID newestOrderId = UUID.randomUUID();
        UUID middleOrderId = UUID.randomUUID();
        createOrderNotification(customerId, oldestOrderId, "2026-12-01T10:00:00Z");
        createOrderNotification(customerId, newestOrderId, "2026-12-03T10:00:00Z");
        createOrderNotification(customerId, middleOrderId, "2026-12-02T10:00:00Z");

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].orderId").value(newestOrderId.toString()))
                .andExpect(jsonPath("$.items[1].orderId").value(middleOrderId.toString()))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(oldestOrderId.toString()));
    }

    @Test
    void filtersNotificationsByTypeAndStatus() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String orderMessage = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                orderId,
                customerId
        );
        orderCreatedHandler.handle(
                jsonMapper.readValue(orderMessage, OrderEvent.class),
                orderMessage
        );
        String paymentMessage = NotificationEventFixtures.paymentSucceededMessage(
                UUID.randomUUID(),
                UUID.randomUUID(),
                orderId,
                customerId
        );
        paymentResultHandler.handle(
                jsonMapper.readValue(paymentMessage, PaymentResultEvent.class),
                paymentMessage
        );

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("type", "PAYMENT_SUCCEEDED")
                        .param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].type").value("PAYMENT_SUCCEEDED"));

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("type", "ORDER_CREATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].type").value("ORDER_CREATED"));

        mockMvc.perform(get("/api/notifications")
                        .param("customerId", customerId.toString())
                        .param("status", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void rejectsInvalidNotificationQueryParameters() throws Exception {
        assertBadRequest(get("/api/notifications").param("size", "0"));
        assertBadRequest(get("/api/notifications").param("size", "101"));
        assertBadRequest(get("/api/notifications").param("page", "-1"));
        assertBadRequest(get("/api/notifications").param("type", "UNKNOWN"));
        assertBadRequest(get("/api/notifications").param("status", "UNKNOWN"));
        assertBadRequest(get("/api/notifications").param("unread", "maybe"));
        assertBadRequest(get("/api/notifications").param("customerId", "not-a-uuid"));
    }

    @Test
    void rejectsMissingCustomerIdOnReadEndpoints() throws Exception {
        mockMvc.perform(post("/api/notifications/read-all"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/notifications/{notificationId}/read", UUID.randomUUID()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsMalformedNotificationId() throws Exception {
        assertBadRequest(get("/api/notifications/not-a-uuid"));
        assertBadRequest(post("/api/notifications/read-all").param("customerId", "not-a-uuid"));
    }

    @Test
    void rejectsMalformedOrderIdQuery() throws Exception {
        assertBadRequest(get("/api/notifications").param("orderId", "not-a-uuid"));
    }

    private void createOrderNotification(
            UUID customerId,
            UUID orderId,
            String createdAt
    ) throws Exception {
        String message = NotificationEventFixtures.orderCreatedMessage(
                UUID.randomUUID(),
                orderId,
                customerId
        );
        orderCreatedHandler.handle(jsonMapper.readValue(message, OrderEvent.class), message);
        jdbcTemplate.update(
                "UPDATE notifications SET created_at = ? WHERE order_id = ?",
                Timestamp.from(Instant.parse(createdAt)),
                orderId
        );
    }

    private void assertBadRequest(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request
    ) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("Invalid request"))
                .andExpect(jsonPath("$.code").doesNotExist());
    }
}
