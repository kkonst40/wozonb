package com.example.payment.api;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.application.PaymentChargeFactory;
import com.example.payment.domain.PaymentAttempt;
import com.example.payment.gateway.PaymentGateway;
import com.example.payment.repository.PaymentRepository;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest(properties = {
        "app.retry.poll-interval=1h",
        "app.retry.reconciliation-poll-interval=1h",
        "app.outbox.poll-interval=1h"
})
class AdminPaymentControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private PaymentChargeFactory paymentChargeFactory;

    @Autowired
    private PaymentGateway paymentGateway;

    @Test
    void requiresBearerHeaderForManualQueueAndActions() throws Exception {
        mockMvc.perform(get("/api/admin/payments/manual-reconciliation"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));

        UUID paymentId = insertManualPayment(false).paymentId();
        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", paymentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LOOKUP_ONLY\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
    }

    @Test
    void lookupOnlyDoesNotChangePaymentOrCreateOutboxEvent() throws Exception {
        UUID paymentId = insertManualPayment(false).paymentId();

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", paymentId)
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LOOKUP_ONLY\",\"operator\":\"support-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("LOOKUP_NOT_FOUND"))
                .andExpect(jsonPath("$.status").value("MANUAL_RECONCILIATION_REQUIRED"));

        assertEquals("MANUAL_RECONCILIATION_REQUIRED", statusOf(paymentId));
        assertEquals(0, outboxCount(paymentId));
    }

    @Test
    void reconcileCompletesFromStoredCharge() throws Exception {
        PaymentAttempt attempt = insertManualPayment(false);
        createCharge(attempt);

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", attempt.paymentId())
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"RECONCILE\",\"operator\":\"support-1\",\"note\":\"lookup\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("COMPLETED_APPROVED"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertEquals("SUCCEEDED", statusOf(attempt.paymentId()));
        assertEquals(1, outboxCount(attempt.paymentId()));
        assertEquals("PaymentSucceeded", outboxValue(attempt.paymentId(), "eventType"));
    }

    @Test
    void reconcileWithoutChargeMarksPaymentFailed() throws Exception {
        UUID paymentId = insertManualPayment(false).paymentId();

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", paymentId)
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"RECONCILE\",\"operator\":\"support-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("COMPLETED_FAILED"))
                .andExpect(jsonPath("$.status").value("FAILED"));

        assertEquals("FAILED", statusOf(paymentId));
        assertEquals(1, outboxCount(paymentId));
        assertEquals("PaymentFailed", outboxValue(paymentId, "eventType"));
    }

    @Test
    void lookupAndRetryUsesSamePaymentAndIdempotencyKey() throws Exception {
        PaymentAttempt attempt = insertManualPayment(false);

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", attempt.paymentId())
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LOOKUP_AND_RETRY\",\"operator\":\"support-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("CHARGE_APPROVED"))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ?",
                Integer.class,
                attempt.orderId()
        ));
        assertEquals(attempt.idempotencyKey(), jdbcTemplate.queryForObject(
                "SELECT idempotency_key FROM payments WHERE id = ?",
                String.class,
                attempt.paymentId()
        ));
        assertEquals(1, outboxCount(attempt.paymentId()));
    }

    @Test
    void repeatedManualRequestIsRejectedAfterTerminalState() throws Exception {
        PaymentAttempt attempt = insertManualPayment(false);
        createCharge(attempt);

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", attempt.paymentId())
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"RECONCILE\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", attempt.paymentId())
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"RECONCILE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("manual_reconciliation_conflict"));
    }

    @Test
    void queueListsOnlyManualPayments() throws Exception {
        PaymentAttempt manual = insertManualPayment(false);

        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.paymentId == '" + manual.paymentId() + "')]").exists());
    }

    @Test
    void queueLimitIsClampedToAtLeastOne() throws Exception {
        insertManualPayment(false);
        insertManualPayment(false);

        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .header("Authorization", "Bearer test")
                        .param("limit", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .header("Authorization", "Bearer test")
                        .param("limit", "-5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void rejectsUnknownPayment() throws Exception {
        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", UUID.randomUUID())
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"LOOKUP_ONLY\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void rejectsMalformedReconciliationMode() throws Exception {
        UUID paymentId = insertManualPayment(false).paymentId();

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", paymentId)
                        .header("Authorization", "Bearer test")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"mode\":\"BOGUS\",\"operator\":\"support-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
    }

    @Test
    void emptyBodyDefaultsToReconcile() throws Exception {
        UUID paymentId = insertManualPayment(false).paymentId();

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", paymentId)
                        .header("Authorization", "Bearer test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("COMPLETED_FAILED"))
                .andExpect(jsonPath("$.status").value("FAILED"));
    }

    @Test
    void requiresBearerSchemeCaseSensitively() throws Exception {
        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .header("Authorization", "bearer test"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));

        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .header("Authorization", "Token test"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("unauthorized"));
    }

    private PaymentAttempt insertManualPayment(boolean withCharge) {
        UUID paymentId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID sourceEventId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID mandateId = UUID.randomUUID();
        String providerPaymentMethodId = "pm_test_visa_" + paymentMethodId;
        String providerMandateId = "mandate_test_" + providerPaymentMethodId;
        String networkTransactionId = "nti_test_" + providerPaymentMethodId;
        String idempotencyKey = "payment:" + sourceEventId;

        jdbcTemplate.update("""
                INSERT INTO inbox_events (event_id, event_type, aggregate_type, aggregate_id, payload)
                VALUES (?, 'OrderCreated', 'Order', ?, '{}'::jsonb)
                """, sourceEventId, orderId);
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
                providerPaymentMethodId,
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
                providerMandateId,
                networkTransactionId
        );
        jdbcTemplate.update("""
                INSERT INTO payments (
                    id, order_id, source_event_id, customer_id, amount, currency, status,
                    idempotency_key, attempt_count, next_attempt_at, processing_started_at,
                    payment_method_id, payment_method_token, mandate_id, network_transaction_id,
                    initiator, stored_credential_reason, stored_credential_usage,
                    manual_reconciliation_since, manual_retry_count, reconciliation_attempts,
                    charge_deadline_at
                )
                VALUES (?, ?, ?, ?, 42.50, 'USD', 'MANUAL_RECONCILIATION_REQUIRED',
                        ?, 1, CURRENT_TIMESTAMP, NULL,
                        ?, ?, ?, ?, 'MERCHANT', 'UNSCHEDULED', 'SUBSEQUENT',
                        CURRENT_TIMESTAMP, 0, 3,
                        CURRENT_TIMESTAMP + INTERVAL '15 minutes')
                """,
                paymentId,
                orderId,
                sourceEventId,
                customerId,
                idempotencyKey,
                paymentMethodId,
                providerPaymentMethodId,
                mandateId,
                networkTransactionId
        );

        return paymentRepository.findAttemptById(paymentId).orElseThrow();
    }

    private void createCharge(PaymentAttempt attempt) {
        paymentGateway.charge(
                paymentChargeFactory.create(attempt),
                attempt.idempotencyKey()
        );
    }

    private String statusOf(UUID paymentId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM payments WHERE id = ?",
                String.class,
                paymentId
        );
    }

    private int outboxCount(UUID paymentId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_result_outbox WHERE payment_id = ?",
                Integer.class,
                paymentId
        );
    }

    private String outboxValue(UUID paymentId, String field) {
        return jdbcTemplate.queryForObject(
                "SELECT payload->>? FROM payment_result_outbox WHERE payment_id = ?",
                String.class,
                field,
                paymentId
        );
    }

    private static void assertEquals(Object expected, Object actual) {
        org.junit.jupiter.api.Assertions.assertEquals(expected, actual);
    }
}
