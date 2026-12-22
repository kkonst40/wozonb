package com.example.payment.api;

import com.example.payment.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest
class PaymentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void getsPaymentByIdAndByOrderId() throws Exception {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        insertPayment(paymentId, orderId, customerId, "SUCCEEDED", new BigDecimal("42.50"), "USD",
                "visa", "4242");

        mockMvc.perform(get("/api/payments/{paymentId}", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount").value(42.5))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.cardBrand").value("visa"))
                .andExpect(jsonPath("$.cardLast4").value("4242"))
                .andExpect(jsonPath("$.gatewayReference").value("gw_" + paymentId));

        mockMvc.perform(get("/api/payments/by-order/{orderId}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.orderId").value(orderId.toString()));
    }

    @Test
    void returnsFullContractFieldsWithoutSensitivePaymentData() throws Exception {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant manualSince = Instant.parse("2026-12-03T10:00:00Z");
        String secretToken = "pm_secret_token_" + paymentId;

        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """, eventId, orderId);
        jdbcTemplate.update("""
                INSERT INTO payment_methods (
                    id, customer_id, provider, provider_customer_id,
                    provider_payment_method_id, token_type, brand, last4,
                    exp_month, exp_year, status, is_default, idempotency_key
                )
                VALUES (?, ?, 'MOCK_PSP', ?, ?, 'PSP_TOKEN', 'visa', '4242',
                        12, 2030, 'ACTIVE', TRUE, ?)
                """,
                paymentMethodId,
                customerId,
                customerId.toString(),
                secretToken,
                "setup:" + paymentMethodId
        );
        jdbcTemplate.update("""
                INSERT INTO payment_mandates (
                    id, payment_method_id, provider_mandate_id, type, status,
                    consent_at, terms_version, initial_network_transaction_id,
                    authentication_status
                )
                VALUES (?, ?, ?, 'UNSCHEDULED', 'ACTIVE',
                        CURRENT_TIMESTAMP, '2026-12', ?, 'NOT_REQUIRED')
                """,
                mandateId,
                paymentMethodId,
                "mandate_secret_" + paymentId,
                "nti_secret_" + paymentId
        );
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, payment_method_id, payment_method_token, mandate_id,
                    network_transaction_id, initiator, stored_credential_reason,
                    stored_credential_usage, card_brand, card_last4, last_error,
                    gateway_reference, attempt_count, reconciliation_attempts,
                    manual_retry_count, manual_reconciliation_since, created_at, completed_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'MANUAL_RECONCILIATION_REQUIRED',
                        ?, ?, ?, ?, ?, 'MERCHANT', 'UNSCHEDULED', 'SUBSEQUENT',
                        'visa', '4242', 'gateway timeout', 'gw_manual',
                        3, 2, 1, ?, ?, NULL)
                """,
                paymentId,
                orderId,
                eventId,
                customerId,
                "payment:" + eventId,
                paymentMethodId,
                secretToken,
                mandateId,
                "nti_secret_" + paymentId,
                Timestamp.from(manualSince),
                Timestamp.from(createdAt)
        );

        MvcResult result = mockMvc.perform(get("/api/payments/{paymentId}", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.status").value("MANUAL_RECONCILIATION_REQUIRED"))
                .andExpect(jsonPath("$.amount").value(42.5))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.paymentMethodId").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$.cardBrand").value("visa"))
                .andExpect(jsonPath("$.cardLast4").value("4242"))
                .andExpect(jsonPath("$.declineCode").doesNotExist())
                .andExpect(jsonPath("$.lastError").value("gateway timeout"))
                .andExpect(jsonPath("$.gatewayReference").value("gw_manual"))
                .andExpect(jsonPath("$.attemptCount").value(3))
                .andExpect(jsonPath("$.reconciliationAttemptCount").value(2))
                .andExpect(jsonPath("$.manualRetryCount").value(1))
                .andExpect(jsonPath("$.manualReconciliationSince").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.completedAt").doesNotExist())
                .andExpect(jsonPath("$.paymentMethodToken").doesNotExist())
                .andExpect(jsonPath("$.networkTransactionId").doesNotExist())
                .andExpect(jsonPath("$.mandateId").doesNotExist())
                .andReturn();

        assertFalse(result.getResponse().getContentAsString().contains("secret"));
    }

    @Test
    void returnsNotFoundForUnknownPaymentOrOrder() throws Exception {
        mockMvc.perform(get("/api/payments/{paymentId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));

        mockMvc.perform(get("/api/payments/by-order/{orderId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void listsPaymentsWithCustomerStatusFilterAndPagination() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID otherCustomer = UUID.randomUUID();
        insertPayment(UUID.randomUUID(), UUID.randomUUID(), customerId, "SUCCEEDED",
                new BigDecimal("10.00"), "USD", "visa", "4242");
        insertPayment(UUID.randomUUID(), UUID.randomUUID(), customerId, "DECLINED",
                new BigDecimal("20.00"), "USD", "visa", "0002");
        insertPayment(UUID.randomUUID(), UUID.randomUUID(), otherCustomer, "SUCCEEDED",
                new BigDecimal("30.00"), "USD", "visa", "4242");

        mockMvc.perform(get("/api/payments")
                        .param("customerId", customerId.toString())
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()));

        mockMvc.perform(get("/api/payments")
                        .param("customerId", customerId.toString())
                        .param("status", "DECLINED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].status").value("DECLINED"))
                .andExpect(jsonPath("$.items[0].amount").value(20.0));
    }

    @Test
    void listsPaymentsSortedByCreatedAtDescThenIdAsc() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID olderId = UUID.randomUUID();
        UUID newerSmallerId = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID newerLargerId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        Instant older = Instant.parse("2026-12-01T10:00:00Z");
        Instant newer = Instant.parse("2026-12-02T10:00:00Z");
        insertPayment(newerLargerId, UUID.randomUUID(), customerId, "SUCCEEDED",
                new BigDecimal("30.00"), "USD", "visa", "4242", newer);
        insertPayment(olderId, UUID.randomUUID(), customerId, "SUCCEEDED",
                new BigDecimal("10.00"), "USD", "visa", "4242", older);
        insertPayment(newerSmallerId, UUID.randomUUID(), customerId, "SUCCEEDED",
                new BigDecimal("20.00"), "USD", "visa", "4242", newer);

        mockMvc.perform(get("/api/payments")
                        .param("customerId", customerId.toString())
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(3))
                .andExpect(jsonPath("$.items[0].paymentId").value(newerSmallerId.toString()))
                .andExpect(jsonPath("$.items[1].paymentId").value(newerLargerId.toString()))
                .andExpect(jsonPath("$.items[2].paymentId").value(olderId.toString()))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    @Test
    void rejectsInvalidPaymentListParameters() throws Exception {
        mockMvc.perform(get("/api/payments").param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments").param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments").param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments").param("customerId", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payments/{paymentId}", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
    }

    @Test
    void rejectsMissingCustomerIdParameterWithContractError() throws Exception {
        mockMvc.perform(get("/api/payment-methods"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"))
                .andExpect(jsonPath("$.message").value(
                        "Missing required request parameter: customerId"
                ));
    }

    @Test
    void returnsEmptyPageWithDefaultPaginationForUnknownCustomer() throws Exception {
        UUID customerId = UUID.randomUUID();

        mockMvc.perform(get("/api/payments").param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));

        mockMvc.perform(get("/api/payments")
                        .param("customerId", customerId.toString())
                        .param("page", "3")
                        .param("size", "25"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.page").value(3))
                .andExpect(jsonPath("$.size").value(25))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    private void insertPayment(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            String status,
            BigDecimal amount,
            String currency,
            String cardBrand,
            String cardLast4
    ) {
        insertPayment(paymentId, orderId, customerId, status, amount, currency,
                cardBrand, cardLast4, null);
    }

    private void insertPayment(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            String status,
            BigDecimal amount,
            String currency,
            String cardBrand,
            String cardLast4,
            Instant createdAt
    ) {
        UUID eventId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """, eventId, orderId);
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, card_brand, card_last4,
                    gateway_reference, created_at, completed_at
                )
                VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    COALESCE(?, CURRENT_TIMESTAMP),
                    CASE WHEN ? = 'SUCCEEDED' THEN COALESCE(?, CURRENT_TIMESTAMP) ELSE NULL END
                )
                """,
                paymentId,
                orderId,
                eventId,
                customerId,
                amount,
                currency,
                status,
                "payment:" + eventId,
                cardBrand,
                cardLast4,
                "gw_" + paymentId,
                createdAt == null ? null : Timestamp.from(createdAt),
                status,
                createdAt == null ? null : Timestamp.from(createdAt)
        );
    }
}
