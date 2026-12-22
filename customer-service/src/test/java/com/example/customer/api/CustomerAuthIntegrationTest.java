package com.example.customer.api;

import com.example.customer.TestcontainersConfiguration;
import com.example.customer.domain.CustomerEntity;
import com.example.customer.domain.CustomerRefreshSessionEntity;
import com.example.customer.repository.CustomerRefreshSessionRepository;
import com.example.customer.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAuthIntegrationTest {

    private static final String AUTH = "Bearer local-dev-token";
    private static final String SEEDED_CUSTOMER_ID = "44444444-4444-4444-4444-444444444444";
    private static final String SEEDED_EMAIL =
            "customer-44444444-4444-4444-4444-444444444444@example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CustomerRefreshSessionRepository sessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seededDemoPasswordHashMatchesQwertyAndAuthenticates() throws Exception {
        CustomerEntity seeded = customerRepository.findById(UUID.fromString(SEEDED_CUSTOMER_ID))
                .orElseThrow();
        assertTrue(passwordEncoder.matches("qwerty", seeded.getPasswordHash()));
        assertFalse(passwordEncoder.matches("wrong", seeded.getPasswordHash()));
        assertEquals(0L, seeded.getAuthVersion());

        MvcResult login = mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", "  " + SEEDED_EMAIL.toUpperCase() + "  ",
                                "password", "qwerty"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(SEEDED_CUSTOMER_ID))
                .andExpect(jsonPath("$.email").value(SEEDED_EMAIL))
                .andExpect(jsonPath("$.name").value("Demo Customer 4444"))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.updatedAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        JsonNode body = parse(login);
        assertEquals(6, body.size());
        assertNull(body.get("password"));
        assertNull(body.get("passwordHash"));

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", SEEDED_EMAIL, "password", "wrong"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
    }

    @Test
    void createsCustomerWithBcryptPasswordAndNoSecretsInResponses() throws Exception {
        String email = uniqueEmail();
        String password = "  Secret1!  ";

        MvcResult created = mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", email,
                                "name", "Alice",
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.name").value("Alice"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.authVersion").doesNotExist())
                .andReturn();

        JsonNode createdBody = parse(created);
        assertEquals(5, createdBody.size());
        assertNull(createdBody.get("password"));
        assertNull(createdBody.get("passwordHash"));
        assertNull(createdBody.get("authVersion"));
        String customerId = createdBody.get("customerId").asString();

        CustomerEntity stored = customerRepository.findById(UUID.fromString(customerId))
                .orElseThrow();
        assertNotEquals(password, stored.getPasswordHash());
        assertTrue(passwordEncoder.matches(password, stored.getPasswordHash()));
        assertFalse(passwordEncoder.matches(password.trim(), stored.getPasswordHash()));
        assertEquals(0L, stored.getAuthVersion());

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password.trim()))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        MvcResult login = mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email.toUpperCase(), "password", password))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.name").value("Alice"))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        JsonNode loginBody = parse(login);
        assertEquals(6, loginBody.size());
        assertNull(loginBody.get("password"));
        assertNull(loginBody.get("passwordHash"));
    }

    @Test
    void rejectsPasswordPolicyViolationsOnCreate() throws Exception {
        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", uniqueEmail(), "name", "Alice"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        List<String> invalidPasswords = List.of(
                "      ",
                "12345",
                "a".repeat(73),
                "é".repeat(37)
        );
        for (String password : invalidPasswords) {
            mockMvc.perform(post("/v1/customers")
                            .header("Authorization", AUTH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of(
                                    "email", uniqueEmail(),
                                    "name", "Alice",
                                    "password", password
                            ))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("validation_error"));
        }

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", uniqueEmail(),
                                "name", "Alice",
                                "password", "abcdef"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", uniqueEmail(),
                                "name", "Alice",
                                "password", "a".repeat(72)
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", uniqueEmail(),
                                "name", "Alice",
                                "password", "é".repeat(36)
                        ))))
                .andExpect(status().isCreated());
    }

    @Test
    void authenticateReturnsIdenticalUnauthorizedForUnknownEmailAndWrongPassword()
            throws Exception {
        String email = uniqueEmail();
        createCustomer(email, "secret123");

        MvcResult wrongPassword = mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "wrong123"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        MvcResult unknownEmail = mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", uniqueEmail(),
                                "password", "wrong123"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        assertEquals(parse(wrongPassword), parse(unknownEmail));

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "a".repeat(73)))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "not-an-email", "password", "secret123"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void changesPasswordVerifiesCurrentBumpsVersionRevokesAllSessionsAndUpdatesLogin()
            throws Exception {
        String email = uniqueEmail();
        JsonNode created = createCustomer(email, "oldpass");
        String customerId = created.get("customerId").asString();

        mockMvc.perform(put("/v1/customers/{customerId}/password", UUID.randomUUID())
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "oldpass",
                                "newPassword", "newpass1"
                        ))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));

        UUID sessionOne = UUID.randomUUID();
        UUID tokenOne = UUID.randomUUID();
        UUID sessionTwo = UUID.randomUUID();
        UUID tokenTwo = UUID.randomUUID();
        createSession(customerId, sessionOne, tokenOne, 0L, future());
        createSession(customerId, sessionTwo, tokenTwo, 0L, future());

        assertActive(customerId, sessionOne, 0L, true);

        mockMvc.perform(put("/v1/customers/{customerId}/password", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "wrong",
                                "newPassword", "newpass1"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_current_password"));

        mockMvc.perform(put("/v1/customers/{customerId}/password", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "oldpass",
                                "newPassword", "12345"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        assertActive(customerId, sessionOne, 0L, true);
        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "oldpass"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authVersion").value(0));

        mockMvc.perform(put("/v1/customers/{customerId}/password", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "oldpass",
                                "newPassword", "newpass1"
                        ))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "oldpass"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", "newpass1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.authVersion").value(1));

        CustomerEntity stored = customerRepository.findById(UUID.fromString(customerId))
                .orElseThrow();
        assertEquals(1L, stored.getAuthVersion());
        assertTrue(passwordEncoder.matches("newpass1", stored.getPasswordHash()));
        assertFalse(passwordEncoder.matches("oldpass", stored.getPasswordHash()));

        List<CustomerRefreshSessionEntity> sessions =
                sessionRepository.findAllById(List.of(tokenOne, tokenTwo));
        assertEquals(2, sessions.size());
        for (CustomerRefreshSessionEntity session : sessions) {
            assertNotNull(session.getRevokedAt());
        }

        assertActive(customerId, sessionOne, 0L, false);
        assertActive(customerId, sessionOne, 1L, false);

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                customerId,
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        UUID sessionThree = UUID.randomUUID();
        createSession(customerId, sessionThree, UUID.randomUUID(), 1L, future());
        assertActive(customerId, sessionThree, 1L, true);
    }

    @Test
    void createAuthSessionValidatesCustomerVersionAndExpiry() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createCustomer(email, "secret123");
        String customerId = created.get("customerId").asString();

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                customerId,
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                1L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                customerId,
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                0L,
                                Instant.now().minusSeconds(1)
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":0}
                                """.formatted(
                                customerId,
                                UUID.randomUUID(),
                                UUID.randomUUID()
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s","sessionId":"%s","tokenId":"%s","expiresAt":"%s"}
                                """.formatted(
                                customerId,
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                future()
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        Instant expiresAt = future();
        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                customerId,
                                sessionId.toString(),
                                tokenId.toString(),
                                0L,
                                expiresAt
                        )))
                .andExpect(status().isNoContent());

        CustomerRefreshSessionEntity stored = sessionRepository.findById(tokenId).orElseThrow();
        assertEquals(sessionId, stored.getSessionId());
        assertEquals(UUID.fromString(customerId), stored.getCustomerId());
        assertEquals(0L, stored.getAuthVersion());
        assertEquals(expiresAt, stored.getExpiresAt());
        assertNull(stored.getRevokedAt());
        assertNotNull(stored.getCreatedAt());
        assertActive(customerId, sessionId, 0L, true);
    }

    @Test
    void rotateAuthSessionReturnsProfileAndRotatesToken() throws Exception {
        String email = uniqueEmail();
        String customerId = createCustomer(email, "secret123").get("customerId").asString();
        UUID sessionId = UUID.randomUUID();
        UUID oldTokenId = UUID.randomUUID();
        createSession(customerId, sessionId, oldTokenId, 0L, future());
        UUID newTokenId = UUID.randomUUID();
        Instant newExpiresAt = future();

        MvcResult rotated = mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                oldTokenId.toString(),
                                newTokenId.toString(),
                                0L,
                                newExpiresAt
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.name").value("Created"))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        JsonNode body = parse(rotated);
        assertEquals(6, body.size());
        assertNull(body.get("passwordHash"));
        assertNull(body.get("password"));

        CustomerRefreshSessionEntity oldRow = sessionRepository.findById(oldTokenId).orElseThrow();
        assertNotNull(oldRow.getRevokedAt());
        CustomerRefreshSessionEntity newRow = sessionRepository.findById(newTokenId).orElseThrow();
        assertEquals(sessionId, newRow.getSessionId());
        assertEquals(UUID.fromString(customerId), newRow.getCustomerId());
        assertEquals(0L, newRow.getAuthVersion());
        assertEquals(newExpiresAt, newRow.getExpiresAt());
        assertNull(newRow.getRevokedAt());
        assertNotNull(newRow.getCreatedAt());
        assertActive(customerId, sessionId, 0L, true);

        UUID thirdTokenId = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                newTokenId.toString(),
                                thirdTokenId.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.authVersion").value(0));
        assertNotNull(sessionRepository.findById(newTokenId).orElseThrow().getRevokedAt());
        assertNull(sessionRepository.findById(thirdTokenId).orElseThrow().getRevokedAt());
        assertActive(customerId, sessionId, 0L, true);
    }

    @Test
    void rotateAuthSessionReplayRevokesSessionFamilyAndPersists() throws Exception {
        String customerId = createCustomer(uniqueEmail(), "secret123")
                .get("customerId")
                .asString();
        UUID sessionId = UUID.randomUUID();
        UUID firstTokenId = UUID.randomUUID();
        createSession(customerId, sessionId, firstTokenId, 0L, future());
        UUID secondTokenId = UUID.randomUUID();
        rotate(customerId, sessionId, firstTokenId, secondTokenId, 0L, future());
        assertActive(customerId, sessionId, 0L, true);

        UUID thirdTokenId = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                firstTokenId.toString(),
                                thirdTokenId.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        assertNotNull(sessionRepository.findById(firstTokenId).orElseThrow().getRevokedAt());
        assertNotNull(sessionRepository.findById(secondTokenId).orElseThrow().getRevokedAt());
        assertTrue(sessionRepository.findById(thirdTokenId).isEmpty());
        assertActive(customerId, sessionId, 0L, false);
    }

    @Test
    void rotateAuthSessionRejectsInvalidExpiryMissingMismatchedAndExpiredTokens()
            throws Exception {
        String customerId = createCustomer(uniqueEmail(), "secret123")
                .get("customerId")
                .asString();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        createSession(customerId, sessionId, tokenId, 0L, future());

        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                tokenId.toString(),
                                UUID.randomUUID().toString(),
                                0L,
                                Instant.now().minusSeconds(1)
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                UUID.randomUUID().toString(),
                                UUID.randomUUID().toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        UUID mismatchedNewToken = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                UUID.randomUUID().toString(),
                                tokenId.toString(),
                                mismatchedNewToken.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                UUID.randomUUID().toString(),
                                sessionId.toString(),
                                tokenId.toString(),
                                mismatchedNewToken.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        assertActive(customerId, sessionId, 0L, true);
        assertNull(sessionRepository.findById(tokenId).orElseThrow().getRevokedAt());
        assertTrue(sessionRepository.findById(mismatchedNewToken).isEmpty());

        jdbcTemplate.update(
                "UPDATE customer_refresh_sessions SET expires_at = ? WHERE token_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)),
                tokenId
        );
        UUID expiredNewToken = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                tokenId.toString(),
                                expiredNewToken.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        assertTrue(sessionRepository.findById(expiredNewToken).isEmpty());
        assertActive(customerId, sessionId, 0L, false);
    }

    @Test
    void rotateAuthSessionRevokesAllSessionsOnVersionMismatch() throws Exception {
        String customerId = createCustomer(uniqueEmail(), "secret123")
                .get("customerId")
                .asString();
        UUID sessionOne = UUID.randomUUID();
        UUID tokenOne = UUID.randomUUID();
        UUID sessionTwo = UUID.randomUUID();
        UUID tokenTwo = UUID.randomUUID();
        createSession(customerId, sessionOne, tokenOne, 0L, future());
        createSession(customerId, sessionTwo, tokenTwo, 0L, future());

        jdbcTemplate.update(
                "UPDATE customers SET auth_version = 1 WHERE customer_id = ?",
                UUID.fromString(customerId)
        );
        UUID newToken = UUID.randomUUID();
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionOne.toString(),
                                tokenOne.toString(),
                                newToken.toString(),
                                0L,
                                future()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        assertNotNull(sessionRepository.findById(tokenOne).orElseThrow().getRevokedAt());
        assertNotNull(sessionRepository.findById(tokenTwo).orElseThrow().getRevokedAt());
        assertTrue(sessionRepository.findById(newToken).isEmpty());
        assertActive(customerId, sessionOne, 0L, false);
        assertActive(customerId, sessionTwo, 0L, false);
    }

    @Test
    void revokeAuthSessionIsIdempotentAndScopedToSession() throws Exception {
        String customerId = createCustomer(uniqueEmail(), "secret123")
                .get("customerId")
                .asString();
        UUID sessionOne = UUID.randomUUID();
        UUID tokenOne = UUID.randomUUID();
        UUID sessionTwo = UUID.randomUUID();
        UUID tokenTwo = UUID.randomUUID();
        createSession(customerId, sessionOne, tokenOne, 0L, future());
        createSession(customerId, sessionTwo, tokenTwo, 0L, future());

        mockMvc.perform(post("/v1/customers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", customerId,
                                "sessionId", sessionOne.toString()
                        ))))
                .andExpect(status().isNoContent());

        Instant firstRevokedAt = sessionRepository.findById(tokenOne)
                .orElseThrow()
                .getRevokedAt();
        assertNotNull(firstRevokedAt);
        assertNull(sessionRepository.findById(tokenTwo).orElseThrow().getRevokedAt());
        assertActive(customerId, sessionOne, 0L, false);
        assertActive(customerId, sessionTwo, 0L, true);

        mockMvc.perform(post("/v1/customers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", customerId,
                                "sessionId", sessionOne.toString()
                        ))))
                .andExpect(status().isNoContent());
        assertEquals(
                firstRevokedAt,
                sessionRepository.findById(tokenOne).orElseThrow().getRevokedAt()
        );

        mockMvc.perform(post("/v1/customers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", UUID.randomUUID().toString(),
                                "sessionId", UUID.randomUUID().toString()
                        ))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/v1/customers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId":"%s"}
                                """.formatted(customerId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void authStateReturnsActiveOnlyForCurrentVersionUnexpiredUnrevokedSession()
            throws Exception {
        mockMvc.perform(post("/v1/customers/auth-state")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", UUID.randomUUID().toString(),
                                "sessionId", UUID.randomUUID().toString(),
                                "authVersion", 0
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        String customerId = createCustomer(uniqueEmail(), "secret123")
                .get("customerId")
                .asString();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        createSession(customerId, sessionId, tokenId, 0L, future());

        assertActive(customerId, sessionId, 0L, true);
        assertActive(customerId, sessionId, 1L, false);
        assertActive(customerId, UUID.randomUUID(), 0L, false);

        jdbcTemplate.update(
                "UPDATE customer_refresh_sessions SET expires_at = ? WHERE token_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(60)),
                tokenId
        );
        assertActive(customerId, sessionId, 0L, false);

        UUID secondToken = UUID.randomUUID();
        UUID secondSession = UUID.randomUUID();
        createSession(customerId, secondSession, secondToken, 0L, future());
        assertActive(customerId, secondSession, 0L, true);
        mockMvc.perform(post("/v1/customers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", customerId,
                                "sessionId", secondSession.toString()
                        ))))
                .andExpect(status().isNoContent());
        assertActive(customerId, secondSession, 0L, false);

        UUID thirdSession = UUID.randomUUID();
        createSession(customerId, thirdSession, UUID.randomUUID(), 0L, future());
        assertActive(customerId, thirdSession, 0L, true);
        jdbcTemplate.update(
                "UPDATE customers SET auth_version = 1 WHERE customer_id = ?",
                UUID.fromString(customerId)
        );
        assertActive(customerId, thirdSession, 0L, false);
        assertActive(customerId, thirdSession, 1L, false);

        mockMvc.perform(post("/v1/customers/auth-state")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }

    @Test
    void profileUpdateDoesNotChangePasswordOrAuthVersion() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createCustomer(email, "secret123");
        String customerId = created.get("customerId").asString();
        String newEmail = uniqueEmail();

        mockMvc.perform(put("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", newEmail, "name", "Renamed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newEmail));

        CustomerEntity stored = customerRepository.findById(UUID.fromString(customerId))
                .orElseThrow();
        assertTrue(passwordEncoder.matches("secret123", stored.getPasswordHash()));
        assertEquals(0L, stored.getAuthVersion());
        mockMvc.perform(post("/v1/customers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", newEmail, "password", "secret123"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authVersion").value(0));
    }

    private JsonNode createCustomer(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", email,
                                "name", "Created",
                                "password", password
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return parse(result);
    }

    private void createSession(
            String customerId,
            UUID sessionId,
            UUID tokenId,
            long authVersion,
            Instant expiresAt
    ) throws Exception {
        mockMvc.perform(post("/v1/customers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sessionPayload(
                                customerId,
                                sessionId.toString(),
                                tokenId.toString(),
                                authVersion,
                                expiresAt
                        )))
                .andExpect(status().isNoContent());
    }

    private void rotate(
            String customerId,
            UUID sessionId,
            UUID oldTokenId,
            UUID newTokenId,
            long authVersion,
            Instant newExpiresAt
    ) throws Exception {
        mockMvc.perform(post("/v1/customers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rotatePayload(
                                customerId,
                                sessionId.toString(),
                                oldTokenId.toString(),
                                newTokenId.toString(),
                                authVersion,
                                newExpiresAt
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authVersion").value(authVersion));
    }

    private void assertActive(
            String customerId,
            UUID sessionId,
            long authVersion,
            boolean expected
    ) throws Exception {
        mockMvc.perform(post("/v1/customers/auth-state")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "customerId", customerId,
                                "sessionId", sessionId.toString(),
                                "authVersion", authVersion
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(expected));
    }

    private String sessionPayload(
            String customerId,
            String sessionId,
            String tokenId,
            long authVersion,
            Instant expiresAt
    ) {
        return json(Map.of(
                "customerId", customerId,
                "sessionId", sessionId,
                "tokenId", tokenId,
                "authVersion", authVersion,
                "expiresAt", expiresAt.toString()
        ));
    }

    private String rotatePayload(
            String customerId,
            String sessionId,
            String oldTokenId,
            String newTokenId,
            long authVersion,
            Instant newExpiresAt
    ) {
        return json(Map.of(
                "customerId", customerId,
                "sessionId", sessionId,
                "oldTokenId", oldTokenId,
                "newTokenId", newTokenId,
                "authVersion", authVersion,
                "newExpiresAt", newExpiresAt.toString()
        ));
    }

    private String json(Map<String, Object> body) {
        return jsonMapper.writeValueAsString(body);
    }

    private JsonNode parse(MvcResult result) throws Exception {
        return jsonMapper.readTree(result.getResponse().getContentAsString());
    }

    private String uniqueEmail() {
        return "auth-test-" + UUID.randomUUID() + "@example.com";
    }

    private Instant future() {
        return Instant.now().plusSeconds(120).truncatedTo(ChronoUnit.MICROS);
    }
}
