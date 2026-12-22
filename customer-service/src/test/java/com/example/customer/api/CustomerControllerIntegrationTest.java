package com.example.customer.api;

import com.example.customer.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerControllerIntegrationTest {

    private static final String AUTH = "Bearer local-dev-token";
    private static final String SEEDED_CUSTOMER_ID = "44444444-4444-4444-4444-444444444444";
    private static final String OTHER_SEEDED_EMAIL =
            "customer-33333333-3333-3333-3333-333333333333@example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void returnsSeededCustomerMatchingContractFixture() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/customers/{customerId}", SEEDED_CUSTOMER_ID)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andReturn();

        JsonNode actual = jsonMapper.readTree(result.getResponse().getContentAsString());
        JsonNode expected = jsonMapper.readTree(fixture("customer-response.json"));
        assertEquals(expected, actual);
    }

    @Test
    void rejectsMissingOrInvalidAuthorization() throws Exception {
        mockMvc.perform(get("/v1/customers/{customerId}", SEEDED_CUSTOMER_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(get("/v1/customers/{customerId}", SEEDED_CUSTOMER_ID)
                        .header("Authorization", "Bearer wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void createsAndReadsCustomer() throws Exception {
        String email = uniqueEmail();

        MvcResult created = mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"  Alice  ","password":"secret123"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.matchesPattern(
                        "/v1/customers/[0-9a-f-]{36}")))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.name").value("Alice"))
                .andReturn();

        JsonNode body = jsonMapper.readTree(created.getResponse().getContentAsString());
        String customerId = body.get("customerId").asString();

        mockMvc.perform(get("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws Exception {
        String email = uniqueEmail();

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"First","password":"secret123"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"Second","password":"secret123"}
                                """.formatted(email.toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_email"));
    }

    @Test
    void listsCustomersWithPagination() throws Exception {
        mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2));
    }

    @Test
    void listsCustomersOrderedByCreatedAtDescThenCustomerId() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("page", "0")
                        .param("size", "100"))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode items = jsonMapper.readTree(result.getResponse().getContentAsString()).get("items");
        assertTrue(items.size() >= 2);
        int seeded3333Index = -1;
        int seeded4444Index = -1;
        for (int index = 0; index < items.size(); index++) {
            JsonNode current = items.get(index);
            if ("33333333-3333-3333-3333-333333333333".equals(current.get("customerId").asString())) {
                seeded3333Index = index;
            }
            if (SEEDED_CUSTOMER_ID.equals(current.get("customerId").asString())) {
                seeded4444Index = index;
            }
            if (index == 0) {
                continue;
            }
            JsonNode previous = items.get(index - 1);
            Instant previousCreatedAt = Instant.parse(previous.get("createdAt").asString());
            Instant currentCreatedAt = Instant.parse(current.get("createdAt").asString());
            String previousId = previous.get("customerId").asString();
            String currentId = current.get("customerId").asString();
            assertTrue(
                    previousCreatedAt.isAfter(currentCreatedAt)
                            || (previousCreatedAt.equals(currentCreatedAt)
                            && previousId.compareTo(currentId) <= 0),
                    "Unexpected customer ordering at index " + index
            );
        }
        assertTrue(seeded3333Index >= 0, "Seeded customer 3333 must be listed");
        assertTrue(seeded4444Index >= 0, "Seeded customer 4444 must be listed");
        assertTrue(seeded3333Index < seeded4444Index);
    }

    @Test
    void updatesCustomer() throws Exception {
        JsonNode created = createCustomer(uniqueEmail());
        String customerId = created.get("customerId").asString();
        String updatedEmail = uniqueEmail();

        mockMvc.perform(put("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"Updated"}
                                """.formatted(updatedEmail)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(updatedEmail))
                .andExpect(jsonPath("$.name").value("Updated"));

        mockMvc.perform(get("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(updatedEmail));
    }

    @Test
    void updatesCustomerKeepingSameEmailAndClearsBlankName() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createCustomer(email);
        String customerId = created.get("customerId").asString();

        MvcResult updated = mockMvc.perform(put("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  %s  ","name":"   "}
                                """.formatted(email.toUpperCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();

        JsonNode body = jsonMapper.readTree(updated.getResponse().getContentAsString());
        assertTrue(body.get("name").isNull());
    }

    @Test
    void rejectsUpdateToExistingEmail() throws Exception {
        JsonNode created = createCustomer(uniqueEmail());
        String customerId = created.get("customerId").asString();

        mockMvc.perform(put("/v1/customers/{customerId}", customerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"Updated"}
                                """.formatted(OTHER_SEEDED_EMAIL)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_email"));
    }

    @Test
    void returnsNotFoundForUnknownCustomer() throws Exception {
        mockMvc.perform(get("/v1/customers/{customerId}", UUID.randomUUID())
                        .header("Authorization", AUTH))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));

        mockMvc.perform(put("/v1/customers/{customerId}", UUID.randomUUID())
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"Updated"}
                                """.formatted(uniqueEmail())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        mockMvc.perform(get("/v1/customers/not-a-uuid")
                        .header("Authorization", AUTH))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/customers")
                        .header("Authorization", AUTH)
                        .param("page", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"   ","name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        JsonNode existing = createCustomer(uniqueEmail());
        mockMvc.perform(put("/v1/customers/{customerId}", existing.get("customerId").asString())
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"not-an-email","name":"Alice"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void rejectsMissingEmailParameterOnLookup() throws Exception {
        mockMvc.perform(get("/v1/customers/by-email")
                        .header("Authorization", AUTH))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void rejectsMalformedEmails() throws Exception {
        for (String invalidEmail : java.util.List.of(
                "a@b..com",
                "a@b.c.",
                "a@-b.com",
                "a..b@example.com",
                "a b@example.com"
        )) {
            mockMvc.perform(post("/v1/customers")
                            .header("Authorization", AUTH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"email":"%s","name":"Alice","password":"secret123"}
                                    """.formatted(invalidEmail)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("validation_error"));
        }
    }

    @Test
    void validatesLengthsAfterTrim() throws Exception {
        String boundaryEmail = uniqueBoundaryEmail();
        String boundaryName = "n".repeat(200);

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  %s  ","name":"  %s  ","password":"secret123"}
                                """.formatted(boundaryEmail, boundaryName)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(boundaryEmail))
                .andExpect(jsonPath("$.name").value(boundaryName));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  %s  ","name":"Alice","password":"secret123"}
                                """.formatted(boundaryEmail + "x")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"  %s  ","password":"secret123"}
                                """.formatted(uniqueEmail(), "n".repeat(201))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void findsCustomerByNormalizedEmail() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createCustomer(email);
        String customerId = created.get("customerId").asString();

        mockMvc.perform(get("/v1/customers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "  " + email.toUpperCase() + "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId))
                .andExpect(jsonPath("$.email").value(email));

        mockMvc.perform(get("/v1/customers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", uniqueEmail()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));

        mockMvc.perform(get("/v1/customers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "not-an-email"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/customers/by-email")
                        .param("email", email))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void exposesHealthWithoutAuthorization() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    private JsonNode createCustomer(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/v1/customers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","name":"Created","password":"secret123"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(result.getResponse().getContentAsString());
    }

    private String uniqueEmail() {
        return "test-" + UUID.randomUUID() + "@example.com";
    }

    private String uniqueBoundaryEmail() {
        String prefix = "test-" + UUID.randomUUID();
        String local = prefix + "a".repeat(64 - prefix.length());
        String domain = String.join(
                ".",
                "b".repeat(63),
                "c".repeat(63),
                "d".repeat(63),
                "e".repeat(63)
        );
        return local + "@" + domain;
    }

    private String fixture(String name) throws Exception {
        try (var stream = getClass().getResourceAsStream("/contracts/" + name)) {
            if (stream == null) {
                throw new IllegalStateException("Missing contract fixture: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
