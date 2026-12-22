package com.example.payment.api;

import com.example.payment.TestcontainersConfiguration;
import com.example.payment.repository.PaymentMethodRepository;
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

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@AutoConfigureMockMvc
@SpringBootTest
class PaymentMethodControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PaymentMethodRepository paymentMethodRepository;

    @Test
    void bindsFrictionlessCardAndReturnsMaskedData() throws Exception {
        UUID customerId = UUID.randomUUID();
        String providerId = "pm_test_visa_" + customerId;
        String body = bindBody(customerId, providerId);

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.brand").value("visa"))
                .andExpect(jsonPath("$.last4").value("4242"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.mandateId").isNotEmpty())
                .andExpect(jsonPath("$.nextAction").doesNotExist())
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.revokedAt").value(nullValue()))
                .andExpect(jsonPath("$.providerPaymentMethodId").doesNotExist())
                .andExpect(jsonPath("$.paymentMethodToken").doesNotExist());

        mockMvc.perform(get("/api/payment-methods")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].last4").value("4242"))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[0].createdAt").isNotEmpty())
                .andExpect(jsonPath("$[0].revokedAt").value(nullValue()));
    }

    @Test
    void bindingIsIdempotent() throws Exception {
        UUID customerId = UUID.randomUUID();
        String body = bindBody(customerId, "pm_test_visa_" + customerId);

        String first = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String second = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        String firstId = jsonMapper.readTree(first).get("id").asString();
        String secondId = jsonMapper.readTree(second).get("id").asString();
        org.junit.jupiter.api.Assertions.assertEquals(firstId, secondId);
    }

    @Test
    void bindingIdempotencyRejectsChangedConsentTerms() throws Exception {
        UUID customerId = UUID.randomUUID();
        String providerId = "pm_test_visa_" + customerId;
        String body = bindBody(customerId, providerId);
        String idempotencyKey = "setup:" + customerId;

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());

        String changedTerms = body.replace("2026-12", "2027-01");
        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(changedTerms))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsUnsupportedMandateTypes() throws Exception {
        UUID customerId = UUID.randomUUID();
        String body = bindBody(customerId, "pm_test_visa_" + customerId)
                .replace("UNSCHEDULED", "RECURRING");

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void concurrentFirstBindingsKeepExactlyOneDefaultMethod() throws Exception {
        UUID customerId = UUID.randomUUID();
        String firstProviderId = "pm_test_visa_first_" + customerId;
        String secondProviderId = "pm_test_visa_second_" + customerId;
        String firstBody = bindBody(customerId, firstProviderId);
        String secondBody = bindBody(customerId, secondProviderId);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        List<Future<Integer>> futures = new ArrayList<>();

        try {
            futures.add(executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/payment-methods")
                                .header("Idempotency-Key", "setup:first:" + customerId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(firstBody))
                        .andReturn().getResponse().getStatus();
            }));
            futures.add(executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/payment-methods")
                                .header("Idempotency-Key", "setup:second:" + customerId)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(secondBody))
                        .andReturn().getResponse().getStatus();
            }));
            start.countDown();

            assertEquals(201, futures.get(0).get(10, TimeUnit.SECONDS));
            assertEquals(201, futures.get(1).get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_methods "
                                + "WHERE customer_id = ? AND status = 'ACTIVE' AND is_default = TRUE",
                        Integer.class,
                        customerId
                )
        );
    }

    @Test
    void confirmsThreeDSBinding() throws Exception {
        UUID customerId = UUID.randomUUID();
        String body = bindBody(customerId, "pm_test_3ds_" + customerId);

        String response = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_3DS"))
                .andExpect(jsonPath("$.nextAction.type").value("CONFIRM_3DS"))
                .andReturn().getResponse().getContentAsString();

        String paymentMethodId = jsonMapper.readTree(response).get("id").asString();
        String challengeId = jsonMapper.readTree(response).get("nextAction").get("challengeId").asString();

        mockMvc.perform(post("/api/payment-methods/{id}/confirm", paymentMethodId)
                        .param("customerId", customerId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"challengeId":"%s"}
                                """.formatted(challengeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.mandateId").isNotEmpty())
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.revokedAt").value(nullValue()));
    }

    @Test
    void doesNotActivateThreeDsMethodWithoutMatchingChallenge() throws Exception {
        UUID customerId = UUID.randomUUID();
        String response = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_3ds_" + customerId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String paymentMethodId = jsonMapper.readTree(response).get("id").asString();

        mockMvc.perform(post("/api/payment-methods/{id}/confirm", paymentMethodId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/payment-methods/{id}", paymentMethodId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING_3DS"));
    }

    @Test
    void rejectsUnknownPaymentMethod() throws Exception {
        UUID customerId = UUID.randomUUID();
        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_unknown")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void paymentMethodTableDoesNotStorePanOrCvv() {
        Integer sensitiveColumns = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM information_schema.columns
                WHERE table_name = 'payment_methods'
                  AND column_name IN ('card_number', 'pan', 'cvv', 'cvc')
                """, Integer.class);
        org.junit.jupiter.api.Assertions.assertEquals(0, sensitiveColumns);
    }

    @Test
    void getPaymentMethodRejectsAnotherCustomer() throws Exception {
        UUID owner = UUID.randomUUID();
        String response = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:owner:" + owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(owner, "pm_test_visa_owner_" + owner)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String paymentMethodId = jsonMapper.readTree(response).get("id").asString();

        mockMvc.perform(get("/api/payment-methods/{id}", paymentMethodId)
                        .param("customerId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    void confirmIsIdempotentForActiveMethod() throws Exception {
        UUID customerId = UUID.randomUUID();
        String response = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:3ds-idem:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_3ds_idem_" + customerId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String paymentMethodId = jsonMapper.readTree(response).get("id").asString();
        String challengeId = jsonMapper.readTree(response).get("nextAction").get("challengeId").asString();

        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(post("/api/payment-methods/{id}/confirm", paymentMethodId)
                            .param("customerId", customerId.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"challengeId":"%s"}
                                    """.formatted(challengeId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("ACTIVE"));
        }
    }

    @Test
    void rejectsTokenAlreadyBoundToAnotherCustomer() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID otherCustomer = UUID.randomUUID();
        String token = "pm_test_visa_shared_" + owner;

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:shared:owner:" + owner)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(owner, token)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:shared:other:" + otherCustomer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(otherCustomer, token)))
                .andExpect(status().isConflict());
    }

    @Test
    void firstBoundMethodIsDefaultAndSecondCanBecomeDefault() throws Exception {
        UUID customerId = UUID.randomUUID();
        String firstResponse = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:default:first:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_visa_default_first_" + customerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.revokedAt").value(nullValue()))
                .andReturn().getResponse().getContentAsString();
        String secondResponse = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:default:second:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_visa_default_second_" + customerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isDefault").value(false))
                .andReturn().getResponse().getContentAsString();
        String firstId = jsonMapper.readTree(firstResponse).get("id").asString();
        String secondId = jsonMapper.readTree(secondResponse).get("id").asString();

        mockMvc.perform(post("/api/payment-methods/{id}/default", secondId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(secondId))
                .andExpect(jsonPath("$.isDefault").value(true));
        mockMvc.perform(post("/api/payment-methods/{id}/default", secondId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(secondId))
                .andExpect(jsonPath("$.isDefault").value(true));

        mockMvc.perform(get("/api/payment-methods")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(secondId))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[1].id").value(firstId))
                .andExpect(jsonPath("$[1].isDefault").value(false));

        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_methods "
                                + "WHERE customer_id = ? AND status = 'ACTIVE' AND is_default = TRUE",
                        Integer.class,
                        customerId
                )
        );
    }

    @Test
    void revokingDefaultMethodPromotesAnotherActiveMethodAndKeepsStatuses() throws Exception {
        UUID customerId = UUID.randomUUID();
        String firstResponse = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:revoke:first:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_visa_revoke_first_" + customerId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String secondResponse = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:revoke:second:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_visa_revoke_second_" + customerId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String firstId = jsonMapper.readTree(firstResponse).get("id").asString();
        String secondId = jsonMapper.readTree(secondResponse).get("id").asString();

        mockMvc.perform(delete("/api/payment-methods/{id}", firstId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/payment-methods")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(secondId))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[1].id").value(firstId))
                .andExpect(jsonPath("$[1].status").value("REVOKED"))
                .andExpect(jsonPath("$[1].isDefault").value(false))
                .andExpect(jsonPath("$[1].revokedAt").isNotEmpty());

        // Revoking the last active card leaves no default and is idempotent on repeat.
        mockMvc.perform(delete("/api/payment-methods/{id}", secondId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/payment-methods/{id}", secondId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM payment_methods "
                                + "WHERE customer_id = ? AND status = 'ACTIVE' AND is_default = TRUE",
                        Integer.class,
                        customerId
                )
        );
    }

    @Test
    void defaultAndRevokeRejectPendingOrUnknownMethods() throws Exception {
        UUID customerId = UUID.randomUUID();
        String pendingResponse = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:pending:state:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_3ds_state_" + customerId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_3DS"))
                .andReturn().getResponse().getContentAsString();
        String pendingId = jsonMapper.readTree(pendingResponse).get("id").asString();

        mockMvc.perform(post("/api/payment-methods/{id}/default", pendingId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("payment_method_state_conflict"));

        mockMvc.perform(delete("/api/payment-methods/{id}", pendingId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());
        assertEquals("REVOKED", methodStatus(pendingId));
        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT revoked_at IS NOT NULL FROM payment_methods WHERE id = ?",
                Boolean.class,
                UUID.fromString(pendingId)
        )));
        assertEquals("REVOKED", jdbcTemplate.queryForObject(
                "SELECT status FROM payment_mandates WHERE payment_method_id = ?",
                String.class,
                UUID.fromString(pendingId)
        ));
        assertTrue(Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT revoked_at IS NOT NULL FROM payment_mandates WHERE payment_method_id = ?",
                Boolean.class,
                UUID.fromString(pendingId)
        )));

        mockMvc.perform(delete("/api/payment-methods/{id}", pendingId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/payment-methods/{id}/default", pendingId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("payment_method_state_conflict"));

        mockMvc.perform(post("/api/payment-methods/{id}/default", UUID.randomUUID())
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));

        mockMvc.perform(delete("/api/payment-methods/{id}", UUID.randomUUID())
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void defaultAndRevokeRejectTerminalMethodsAndForeignCustomers() throws Exception {
        UUID owner = UUID.randomUUID();
        UUID otherCustomer = UUID.randomUUID();
        String activeId = bindActive(owner, "terminal-guard-active");
        String failedId = bindActive(owner, "terminal-guard-failed");
        String expiredId = bindActive(owner, "terminal-guard-expired");
        jdbcTemplate.update(
                "UPDATE payment_methods SET status = 'FAILED', is_default = FALSE WHERE id = ?",
                UUID.fromString(failedId)
        );
        jdbcTemplate.update(
                "UPDATE payment_methods SET status = 'EXPIRED', is_default = FALSE WHERE id = ?",
                UUID.fromString(expiredId)
        );

        for (String terminalId : List.of(failedId, expiredId)) {
            mockMvc.perform(post("/api/payment-methods/{id}/default", terminalId)
                            .param("customerId", owner.toString()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("payment_method_state_conflict"));
            mockMvc.perform(delete("/api/payment-methods/{id}", terminalId)
                            .param("customerId", owner.toString()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("payment_method_state_conflict"));
        }
        assertEquals("FAILED", methodStatus(failedId));
        assertEquals("EXPIRED", methodStatus(expiredId));

        mockMvc.perform(delete("/api/payment-methods/{id}", activeId)
                        .param("customerId", otherCustomer.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mockMvc.perform(post("/api/payment-methods/{id}/default", activeId)
                        .param("customerId", otherCustomer.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        assertEquals("ACTIVE", methodStatus(activeId));
        assertTrue(methodIsDefault(activeId));
        assertDefaultInvariant(owner, activeId);
    }

    @Test
    void revokingDefaultPromotesEarliestActiveMethodByCreatedAt() throws Exception {
        UUID customerId = UUID.randomUUID();
        String firstId = bindActive(customerId, "promote-order-a");
        String secondId = bindActive(customerId, "promote-order-b");
        String thirdId = bindActive(customerId, "promote-order-c");
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '3 minutes' WHERE id = ?",
                UUID.fromString(firstId)
        );
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 minutes' WHERE id = ?",
                UUID.fromString(secondId)
        );
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 minute' WHERE id = ?",
                UUID.fromString(thirdId)
        );

        mockMvc.perform(delete("/api/payment-methods/{id}", firstId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());

        assertEquals("REVOKED", methodStatus(firstId));
        assertDefaultInvariant(customerId, secondId);
        assertFalse(methodIsDefault(thirdId));
        mockMvc.perform(get("/api/payment-methods/{id}", secondId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDefault").value(true));
        mockMvc.perform(get("/api/payment-methods/{id}", firstId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVOKED"))
                .andExpect(jsonPath("$.isDefault").value(false))
                .andExpect(jsonPath("$.revokedAt").isNotEmpty());
    }

    @Test
    void rejectsMalformedRequestsWithUnifiedErrorFormat() throws Exception {
        UUID customerId = UUID.randomUUID();
        String body = bindBody(customerId, "pm_test_visa_invalid_" + customerId);

        mockMvc.perform(post("/api/payment-methods")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:invalid-json:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:invalid-body:" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payment-methods/{id}", "not-a-uuid")
                        .param("customerId", customerId.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));

        mockMvc.perform(get("/api/payment-methods")
                        .param("customerId", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid_request"));
    }

    @Test
    void concurrentRevokesOfDefaultAndOtherCardKeepExactlyOneDefault() throws Exception {
        for (int iteration = 0; iteration < 8; iteration++) {
            UUID customerId = UUID.randomUUID();
            String firstId = bindActive(customerId, "concurrent-revoke-a-" + iteration);
            String secondId = bindActive(customerId, "concurrent-revoke-b-" + iteration);
            String thirdId = bindActive(customerId, "concurrent-revoke-c-" + iteration);

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> first = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(delete("/api/payment-methods/{id}", firstId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> second = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(delete("/api/payment-methods/{id}", secondId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertEquals(204, first.get(10, TimeUnit.SECONDS));
                assertEquals(204, second.get(10, TimeUnit.SECONDS));
            } finally {
                executor.shutdownNow();
            }

            assertEquals("REVOKED", methodStatus(firstId));
            assertEquals("REVOKED", methodStatus(secondId));
            assertEquals("ACTIVE", methodStatus(thirdId));
            assertDefaultInvariant(customerId, thirdId);
        }
    }

    @Test
    void concurrentDefaultAndRevokeOnSameCardNeverClearOtherDefault() throws Exception {
        for (int iteration = 0; iteration < 8; iteration++) {
            UUID customerId = UUID.randomUUID();
            String defaultId = bindActive(customerId, "concurrent-default-revoke-a-" + iteration);
            String targetId = bindActive(customerId, "concurrent-default-revoke-b-" + iteration);

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> revoke = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(delete("/api/payment-methods/{id}", targetId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> makeDefault = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/payment-methods/{id}/default", targetId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertEquals(204, revoke.get(10, TimeUnit.SECONDS));
                int makeDefaultStatus = makeDefault.get(10, TimeUnit.SECONDS);
                assertTrue(
                        makeDefaultStatus == 200 || makeDefaultStatus == 409,
                        "Expected 200 or 409 for concurrent default, got " + makeDefaultStatus
                );
            } finally {
                executor.shutdownNow();
            }

            assertEquals("ACTIVE", methodStatus(defaultId));
            assertEquals("REVOKED", methodStatus(targetId));
            assertDefaultInvariant(customerId, defaultId);
        }
    }

    @Test
    void concurrentDefaultSwitchesLeaveExactlyOneDefault() throws Exception {
        for (int iteration = 0; iteration < 6; iteration++) {
            UUID customerId = UUID.randomUUID();
            String firstId = bindActive(customerId, "concurrent-switch-a-" + iteration);
            String secondId = bindActive(customerId, "concurrent-switch-b-" + iteration);
            String thirdId = bindActive(customerId, "concurrent-switch-c-" + iteration);

            CountDownLatch start = new CountDownLatch(1);
            ExecutorService executor = Executors.newFixedThreadPool(2);
            try {
                Future<Integer> secondDefault = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/payment-methods/{id}/default", secondId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                Future<Integer> thirdDefault = executor.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post("/api/payment-methods/{id}/default", thirdId)
                                    .param("customerId", customerId.toString()))
                            .andReturn().getResponse().getStatus();
                });
                start.countDown();

                assertEquals(200, secondDefault.get(10, TimeUnit.SECONDS));
                assertEquals(200, thirdDefault.get(10, TimeUnit.SECONDS));
            } finally {
                executor.shutdownNow();
            }

            assertDefaultInvariant(customerId, null);
            String currentDefault = jdbcTemplate.queryForObject(
                    "SELECT id::text FROM payment_methods WHERE customer_id = ? AND is_default = TRUE",
                    String.class,
                    customerId
            );
            assertTrue(
                    currentDefault.equals(secondId) || currentDefault.equals(thirdId),
                    "Expected one of the explicitly selected cards to be default, got " + currentDefault
            );
            assertEquals(false, methodIsDefault(firstId));
        }
    }

    @Test
    void revokingDefaultRollsBackWhenPromotionCandidateBecomesRevoked() throws Exception {
        UUID customerId = UUID.randomUUID();
        String firstId = bindActive(customerId, "locked-revoke-a");
        String secondId = bindActive(customerId, "locked-revoke-b");
        String thirdId = bindActive(customerId, "locked-revoke-c");
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '3 minutes' WHERE id = ?",
                UUID.fromString(firstId)
        );
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '2 minutes' WHERE id = ?",
                UUID.fromString(secondId)
        );
        jdbcTemplate.update(
                "UPDATE payment_methods SET created_at = CURRENT_TIMESTAMP - INTERVAL '1 minute' WHERE id = ?",
                UUID.fromString(thirdId)
        );

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            boolean committed = false;
            try {
                try (PreparedStatement statement = connection.prepareStatement("""
                        UPDATE payment_methods
                        SET status = 'REVOKED',
                            is_default = FALSE,
                            revoked_at = CURRENT_TIMESTAMP
                        WHERE id = ?
                        """)) {
                    statement.setObject(1, UUID.fromString(secondId));
                    assertEquals(1, statement.executeUpdate());
                }

                Future<Integer> revoke = executor.submit(() -> {
                    try {
                        return mockMvc.perform(delete("/api/payment-methods/{id}", firstId)
                                        .param("customerId", customerId.toString()))
                                .andReturn().getResponse().getStatus();
                    } catch (Exception exception) {
                        return 500;
                    }
                });

                waitForLockWaitOnPaymentMethods();
                connection.commit();
                committed = true;

                int revokeStatus = revoke.get(10, TimeUnit.SECONDS);
                assertTrue(
                        revokeStatus >= 400,
                        "Expected revoke to fail and roll back when promotion target disappears, got " + revokeStatus
                );
            } finally {
                if (!committed) {
                    connection.rollback();
                }
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals("ACTIVE", methodStatus(firstId));
        assertEquals("REVOKED", methodStatus(secondId));
        assertEquals("ACTIVE", methodStatus(thirdId));
        assertDefaultInvariant(customerId, firstId);
    }

    @Test
    void makeDefaultLeavesCurrentDefaultIntactWhenTargetIsNotActive() throws Exception {
        UUID customerId = UUID.randomUUID();
        String defaultId = bindActive(customerId, "guard-default-a");
        String revokedId = bindActive(customerId, "guard-default-b");

        mockMvc.perform(delete("/api/payment-methods/{id}", revokedId)
                        .param("customerId", customerId.toString()))
                .andExpect(status().isNoContent());

        assertEquals(
                0,
                paymentMethodRepository.makeDefault(UUID.fromString(revokedId), customerId)
        );
        assertDefaultInvariant(customerId, defaultId);
        assertEquals(
                1,
                paymentMethodRepository.makeDefault(UUID.fromString(defaultId), customerId)
        );
        assertDefaultInvariant(customerId, defaultId);
    }

    private String bindActive(UUID customerId, String name) throws Exception {
        String response = mockMvc.perform(post("/api/payment-methods")
                        .header("Idempotency-Key", "setup:" + name + ":" + customerId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bindBody(customerId, "pm_test_visa_" + name + "_" + customerId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return jsonMapper.readTree(response).get("id").asString();
    }

    private String methodStatus(String methodId) {
        return jdbcTemplate.queryForObject(
                "SELECT status FROM payment_methods WHERE id = ?",
                String.class,
                UUID.fromString(methodId)
        );
    }

    private boolean methodIsDefault(String methodId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject(
                "SELECT is_default FROM payment_methods WHERE id = ?",
                Boolean.class,
                UUID.fromString(methodId)
        ));
    }

    private void assertDefaultInvariant(UUID customerId, String expectedDefaultId) {
        Integer activeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_methods WHERE customer_id = ? AND status = 'ACTIVE'",
                Integer.class,
                customerId
        );
        Integer activeDefaults = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_methods "
                        + "WHERE customer_id = ? AND status = 'ACTIVE' AND is_default = TRUE",
                Integer.class,
                customerId
        );
        Integer nonActiveDefaults = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_methods "
                        + "WHERE customer_id = ? AND status <> 'ACTIVE' AND is_default = TRUE",
                Integer.class,
                customerId
        );
        assertEquals(activeCount != null && activeCount > 0 ? 1 : 0, activeDefaults);
        assertEquals(0, nonActiveDefaults);
        if (expectedDefaultId != null) {
            String defaultId = jdbcTemplate.queryForObject(
                    "SELECT id::text FROM payment_methods WHERE customer_id = ? AND is_default = TRUE",
                    String.class,
                    customerId
            );
            assertEquals(expectedDefaultId, defaultId);
        }
    }

    private void waitForLockWaitOnPaymentMethods() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM pg_stat_activity
                    WHERE datname = current_database()
                      AND state = 'active'
                      AND wait_event_type = 'Lock'
                      AND query ILIKE '%UPDATE payment_methods%'
                      AND query ILIKE '%is_default = TRUE%'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Timed out waiting for revoke to block on the locked payment method row");
    }

    private String bindBody(UUID customerId, String providerPaymentMethodId) {
        return """
                {
                  "customerId": "%s",
                  "providerPaymentMethodId": "%s",
                  "mandate": {
                    "type": "UNSCHEDULED",
                    "termsVersion": "2026-12"
                  }
                }
                """.formatted(customerId, providerPaymentMethodId);
    }
}
