package com.example.seller.api;

import com.example.seller.TestcontainersConfiguration;
import com.example.seller.domain.SellerEntity;
import com.example.seller.domain.SellerRefreshSessionEntity;
import com.example.seller.repository.SellerRefreshSessionRepository;
import com.example.seller.repository.SellerRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
@Transactional
class SellerControllerIntegrationTest {

    private static final String AUTH = "Bearer local-dev-token";
    private static final String SEEDED_SELLER_ID = "77777777-7777-4777-8777-777777777777";
    private static final String SEEDED_SELLER_8888_ID = "88888888-8888-4888-8888-888888888888";
    private static final String SEEDED_SELLER_9999_ID = "99999999-9999-4999-8999-999999999999";
    private static final String SEEDED_SELLER_AAAA_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    private static final String OTHER_SEEDED_EMAIL =
            "seller-88888888-8888-4888-8888-888888888888@example.com";
    private static final String SEEDED_EMAIL_7777 =
            "seller-77777777-7777-4777-8777-777777777777@example.com";
    private static final String SEEDED_PASSWORD_HASH =
            "$2y$12$a.qAkZoKHobS7EQLNLVUjO2uALdm/GdUsy42krsG7hwXV9rV3UU/i";
    private static final String DEFAULT_PASSWORD = "secret123";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private SellerRepository sellerRepository;

    @Autowired
    private SellerRefreshSessionRepository sessionRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void returnsSeededSellerMatchingContractFixture() throws Exception {
        MvcResult result = mockMvc.perform(get("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_JSON_VALUE))
                .andReturn();

        JsonNode actual = jsonMapper.readTree(result.getResponse().getContentAsString());
        JsonNode expected = jsonMapper.readTree(fixture("seller-response.json"));
        assertEquals(expected, actual);
        assertTrue(!actual.has("passwordHash"));
        assertTrue(!actual.has("authVersion"));
    }

    @Test
    void seededSellersUseQwertyPasswordAndCanAuthenticate() throws Exception {
        List<SellerEntity> seeded = sellerRepository.findAll();
        assertEquals(4, seeded.size());
        for (SellerEntity seller : seeded) {
            assertTrue(passwordEncoder.matches("qwerty", seller.getPasswordHash()));
            assertEquals(0L, seller.getAuthVersion());
        }

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"  %s  ","password":"qwerty"}
                                """.formatted(SEEDED_EMAIL_7777.toUpperCase())))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sellerId").value(SEEDED_SELLER_ID))
                .andExpect(jsonPath("$.name").value("Demo Seller 7777"))
                .andExpect(jsonPath("$.email").value(SEEDED_EMAIL_7777))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.updatedAt").value("2026-01-01T00:00:00Z"))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void authenticateReturnsIdenticalGenericUnauthorizedForUnknownEmailAndWrongPassword()
            throws Exception {
        MvcResult unknownEmail = mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"qwerty"}
                                """.formatted(uniqueEmail())))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        MvcResult wrongPassword = mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"wrong-password"}
                                """.formatted(SEEDED_EMAIL_7777)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andReturn();

        JsonNode unknownBody = jsonMapper.readTree(
                unknownEmail.getResponse().getContentAsString()
        );
        JsonNode wrongBody = jsonMapper.readTree(
                wrongPassword.getResponse().getContentAsString()
        );
        assertEquals(unknownBody, wrongBody);
    }

    @Test
    void rejectsMissingOrInvalidAuthorization() throws Exception {
        mockMvc.perform(get("/v1/sellers/{sellerId}", SEEDED_SELLER_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(get("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .header("Authorization", "Bearer wrong-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(get("/v1/sellers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(post("/v1/sellers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"No Auth","email":"no-auth@example.com","password":"secret123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(put("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"No Auth","email":"no-auth@example.com"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"qwerty"}
                                """.formatted(SEEDED_EMAIL_7777)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void createsAndReadsSellerWithoutExposingPasswordHashOrAuthVersion() throws Exception {
        String email = uniqueEmail();
        String rawEmail = "  " + email.toUpperCase() + "  ";

        MvcResult created = mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"  Alice Shop  ","email":"%s","password":"%s"}
                                """.formatted(rawEmail, DEFAULT_PASSWORD)))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.matchesPattern(
                        "/v1/sellers/[0-9a-f-]{36}")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.name").value("Alice Shop"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.authVersion").doesNotExist())
                .andReturn();

        JsonNode body = jsonMapper.readTree(created.getResponse().getContentAsString());
        String sellerId = body.get("sellerId").asString();
        assertNotNull(body.get("sellerId").asString());
        assertEquals("/v1/sellers/" + sellerId, created.getResponse().getHeader("Location"));
        assertEquals(body.get("createdAt").asString(), body.get("updatedAt").asString());

        SellerEntity stored = sellerRepository.findById(UUID.fromString(sellerId)).orElseThrow();
        assertNotNull(stored.getPasswordHash());
        assertTrue(passwordEncoder.matches(DEFAULT_PASSWORD, stored.getPasswordHash()));
        assertEquals(0L, stored.getAuthVersion());

        mockMvc.perform(get("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.name").value("Alice Shop"))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.createdAt").value(body.get("createdAt").asString()))
                .andExpect(jsonPath("$.updatedAt").value(body.get("updatedAt").asString()))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.authVersion").doesNotExist());

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, DEFAULT_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"wrong-password"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));
    }

    @Test
    void rejectsCreateRequestsViolatingPasswordPolicy() throws Exception {
        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"No Password","email":"%s"}
                                """.formatted(uniqueEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_error"));

        for (String invalidPassword : new String[]{
                "   ",
                "      ",
                "12345",
                "a".repeat(73)
        }) {
            mockMvc.perform(post("/v1/sellers")
                            .header("Authorization", AUTH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"name":"Bad Password","email":"%s","password":"%s"}
                                    """.formatted(uniqueEmail(), invalidPassword)))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(
                            MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("validation_error"));
        }

        String email = uniqueEmail();
        String seventyTwoBytePassword = "p".repeat(72);
        JsonNode created = createSeller(email, seventyTwoBytePassword);
        assertEquals(email, created.get("email").asString());
        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, seventyTwoBytePassword)))
                .andExpect(status().isOk());
    }

    @Test
    void preservesPasswordWhitespaceWithoutTrimmingOnCreateAndAuthenticate() throws Exception {
        String email = uniqueEmail();
        String passwordWithSpaces = "  ab  ";
        createSeller(email, passwordWithSpaces);

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, passwordWithSpaces)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"ab"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));
    }

    @Test
    void rejectsDuplicateEmailIgnoringCase() throws Exception {
        String email = uniqueEmail();

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"First Shop","email":"%s","password":"secret123"}
                                """.formatted(email)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Second Shop","email":"  %s  ","password":"secret123"}
                                """.formatted(email.toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("duplicate_email"))
                .andExpect(jsonPath("$.detail")
                        .value("Seller email already exists: " + email));
    }

    @Test
    void listsSellersWithDefaultPaginationSortedByCreatedAtDesc() throws Exception {
        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items.length()").value(4))
                .andExpect(jsonPath("$.items[0].sellerId").value(SEEDED_SELLER_AAAA_ID))
                .andExpect(jsonPath("$.items[0].name").value("Demo Seller AAAA"))
                .andExpect(jsonPath("$.items[0].passwordHash").doesNotExist())
                .andExpect(jsonPath("$.items[0].authVersion").doesNotExist())
                .andExpect(jsonPath("$.items[1].sellerId").value(SEEDED_SELLER_9999_ID))
                .andExpect(jsonPath("$.items[2].sellerId").value(SEEDED_SELLER_8888_ID))
                .andExpect(jsonPath("$.items[3].sellerId").value(SEEDED_SELLER_ID));
    }

    @Test
    void listsSellersWithPagination() throws Exception {
        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].sellerId").value(SEEDED_SELLER_AAAA_ID))
                .andExpect(jsonPath("$.items[1].sellerId").value(SEEDED_SELLER_9999_ID));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("page", "1")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(4))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].sellerId").value(SEEDED_SELLER_8888_ID))
                .andExpect(jsonPath("$.items[1].sellerId").value(SEEDED_SELLER_ID));
    }

    @Test
    void listsSellersBySellerIdAscendingWhenCreatedAtTies() throws Exception {
        Instant tiedCreatedAt = Instant.parse("2030-01-01T00:00:00Z");
        UUID firstId = UUID.fromString("00000000-0000-4000-8000-000000000001");
        UUID secondId = UUID.fromString("00000000-0000-4000-8000-000000000002");
        sellerRepository.saveAllAndFlush(List.of(
                new SellerEntity(
                        secondId,
                        "Tie Second",
                        "tie-" + secondId + "@example.com",
                        SEEDED_PASSWORD_HASH,
                        tiedCreatedAt
                ),
                new SellerEntity(
                        firstId,
                        "Tie First",
                        "tie-" + firstId + "@example.com",
                        SEEDED_PASSWORD_HASH,
                        tiedCreatedAt
                )
        ));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("page", "0")
                        .param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].sellerId").value(firstId.toString()))
                .andExpect(jsonPath("$.items[1].sellerId").value(secondId.toString()))
                .andExpect(jsonPath("$.totalElements").value(6));
    }

    @Test
    void updatesSeller() throws Exception {
        JsonNode created = createSeller(uniqueEmail());
        String sellerId = created.get("sellerId").asString();
        Instant createdAt = Instant.parse(created.get("createdAt").asString());
        String updatedEmail = uniqueEmail();

        MvcResult updated = mockMvc.perform(put("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"  Updated Shop  ","email":"  %s  "}
                                """.formatted(updatedEmail.toUpperCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.name").value("Updated Shop"))
                .andExpect(jsonPath("$.email").value(updatedEmail))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.authVersion").doesNotExist())
                .andReturn();

        JsonNode updatedBody = jsonMapper.readTree(updated.getResponse().getContentAsString());
        assertEquals(createdAt, Instant.parse(updatedBody.get("createdAt").asString()));
        assertTrue(
                Instant.parse(updatedBody.get("updatedAt").asString()).isAfter(createdAt)
        );

        mockMvc.perform(get("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Shop"))
                .andExpect(jsonPath("$.email").value(updatedEmail))
                .andExpect(jsonPath("$.createdAt").value(created.get("createdAt").asString()))
                .andExpect(jsonPath("$.updatedAt")
                        .value(updatedBody.get("updatedAt").asString()));

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(updatedEmail, DEFAULT_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authVersion").value(0));
    }

    @Test
    void updatesSellerKeepingSameEmailIgnoringCase() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createSeller(email);
        String sellerId = created.get("sellerId").asString();

        mockMvc.perform(put("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Same Email Shop","email":"  %s  "}
                                """.formatted(email.toUpperCase())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.name").value("Same Email Shop"))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void rejectsUpdateToExistingEmail() throws Exception {
        JsonNode created = createSeller(uniqueEmail());
        String sellerId = created.get("sellerId").asString();
        String originalName = created.get("name").asString();
        String originalEmail = created.get("email").asString();

        mockMvc.perform(put("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Shop","email":"  %s  "}
                                """.formatted(OTHER_SEEDED_EMAIL.toUpperCase())))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("duplicate_email"));

        mockMvc.perform(get("/v1/sellers/{sellerId}", sellerId)
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(originalName))
                .andExpect(jsonPath("$.email").value(originalEmail));
    }

    @Test
    void returnsNotFoundForUnknownSeller() throws Exception {
        UUID unknownId = UUID.randomUUID();

        mockMvc.perform(get("/v1/sellers/{sellerId}", unknownId)
                        .header("Authorization", AUTH))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("seller_not_found"))
                .andExpect(jsonPath("$.detail").value("Seller not found: " + unknownId));

        UUID updateUnknownId = UUID.randomUUID();
        mockMvc.perform(put("/v1/sellers/{sellerId}", updateUnknownId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Shop","email":"%s"}
                                """.formatted(uniqueEmail())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("seller_not_found"))
                .andExpect(jsonPath("$.detail").value("Seller not found: " + updateUnknownId));
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        mockMvc.perform(get("/v1/sellers/not-a-uuid")
                        .header("Authorization", AUTH))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("validation_error"))
                .andExpect(jsonPath("$.detail").value("Invalid value for sellerId"));

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice Shop","email":"not-an-email","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","email":"%s","password":"secret123"}
                                """.formatted("a".repeat(201), uniqueEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice Shop","email":"%s","password":"secret123"}
                                """.formatted("a".repeat(309) + "@example.com")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alice Shop"
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"))
                .andExpect(jsonPath("$.detail").value("Malformed request body"));

        mockMvc.perform(put("/v1/sellers/not-a-uuid")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Shop","email":"%s"}
                                """.formatted(uniqueEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(put("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Shop","email":"not-an-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(put("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"   ","email":"valid@example.com"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers")
                        .header("Authorization", AUTH)
                        .param("page", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void changesPasswordVerifiesCurrentBumpsAuthVersionAndRevokesSessions() throws Exception {
        JsonNode created = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        String sellerId = created.get("sellerId").asString();
        UUID sellerUuid = UUID.fromString(sellerId);
        String email = created.get("email").asString();
        UUID sessionId = UUID.randomUUID();
        UUID tokenA = UUID.randomUUID();
        UUID tokenB = UUID.randomUUID();
        UUID otherSessionId = UUID.randomUUID();
        UUID otherToken = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);

        createSession(sellerId, sessionId, tokenA, 0L, expiresAt);
        createSession(sellerId, sessionId, tokenB, 0L, expiresAt);
        createSession(sellerId, otherSessionId, otherToken, 0L, expiresAt);
        assertAuthState(sellerId, sessionId, 0L, true);

        mockMvc.perform(put("/v1/sellers/{sellerId}/password", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"wrong-password","newPassword":"new-secret456"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_current_password"));

        mockMvc.perform(put("/v1/sellers/{sellerId}/password", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"%s","newPassword":"short"}
                                """.formatted(DEFAULT_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        UUID unknownSellerId = UUID.randomUUID();
        mockMvc.perform(put("/v1/sellers/{sellerId}/password", unknownSellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"%s","newPassword":"new-secret456"}
                                """.formatted(DEFAULT_PASSWORD)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("seller_not_found"));

        assertAuthState(sellerId, sessionId, 0L, true);

        mockMvc.perform(put("/v1/sellers/{sellerId}/password", sellerId)
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"%s","newPassword":"new-secret456"}
                                """.formatted(DEFAULT_PASSWORD)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, DEFAULT_PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/sellers/authenticate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"new-secret456"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.authVersion").value(1))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertAuthState(sellerId, sessionId, 0L, false);
        assertAuthState(sellerId, sessionId, 1L, false);
        assertNotNull(sessionRepository.findByTokenId(tokenA).orElseThrow().getRevokedAt());
        assertNotNull(sessionRepository.findByTokenId(tokenB).orElseThrow().getRevokedAt());
        assertNotNull(sessionRepository.findByTokenId(otherToken).orElseThrow().getRevokedAt());
        SellerEntity stored = sellerRepository.findById(sellerUuid).orElseThrow();
        assertEquals(1L, stored.getAuthVersion());

        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":0,"expiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                expiresAt
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));
    }

    @Test
    void createsAuthSessionValidatesSellerVersionExpiryAndPersistsRow() throws Exception {
        UUID unknownSellerId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);

        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":0,"expiresAt":"%s"}
                                """.formatted(unknownSellerId, sessionId, tokenId, expiresAt)))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("seller_not_found"));

        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":1,"expiresAt":"%s"}
                                """.formatted(SEEDED_SELLER_ID, sessionId, tokenId, expiresAt)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));

        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":0,"expiresAt":"%s"}
                                """.formatted(
                                SEEDED_SELLER_ID,
                                sessionId,
                                tokenId,
                                Instant.now().minusSeconds(60)
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sessionId":"%s","tokenId":"%s","authVersion":0,"expiresAt":"%s"}
                                """.formatted(sessionId, tokenId, expiresAt)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        createSession(SEEDED_SELLER_ID, sessionId, tokenId, 0L, expiresAt);

        SellerRefreshSessionEntity stored = sessionRepository.findByTokenId(tokenId)
                .orElseThrow();
        assertEquals(sessionId, stored.getSessionId());
        assertEquals(UUID.fromString(SEEDED_SELLER_ID), stored.getSellerId());
        assertEquals(0L, stored.getAuthVersion());
        assertEquals(expiresAt, stored.getExpiresAt());
        assertNotNull(stored.getCreatedAt());
        assertNull(stored.getRevokedAt());
    }

    @Test
    void rotatesAuthSessionAndReplayRevokesSessionFamily() throws Exception {
        JsonNode created = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        String sellerId = created.get("sellerId").asString();
        UUID sessionId = UUID.randomUUID();
        UUID oldTokenId = UUID.randomUUID();
        UUID newTokenId = UUID.randomUUID();
        UUID replayNewTokenId = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);
        Instant newExpiresAt = Instant.now().plusSeconds(7200);

        createSession(sellerId, sessionId, oldTokenId, 0L, expiresAt);

        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                sessionId,
                                oldTokenId,
                                newTokenId,
                                newExpiresAt
                        )))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.name").value("Created Shop"))
                .andExpect(jsonPath("$.email").value(created.get("email").asString()))
                .andExpect(jsonPath("$.authVersion").value(0))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertNotNull(sessionRepository.findByTokenId(oldTokenId).orElseThrow().getRevokedAt());
        SellerRefreshSessionEntity replacement = sessionRepository.findByTokenId(newTokenId)
                .orElseThrow();
        assertEquals(sessionId, replacement.getSessionId());
        assertEquals(newExpiresAt, replacement.getExpiresAt());
        assertNotNull(replacement.getCreatedAt());
        assertNull(replacement.getRevokedAt());
        assertAuthState(sellerId, sessionId, 0L, true);

        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                sessionId,
                                oldTokenId,
                                replayNewTokenId,
                                newExpiresAt
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        SellerRefreshSessionEntity revokedReplacement = sessionRepository
                .findByTokenId(newTokenId)
                .orElseThrow();
        assertNotNull(revokedReplacement.getRevokedAt());
        assertAuthState(sellerId, sessionId, 0L, false);
    }

    @Test
    void rejectsRotationForExpiredTokenVersionMismatchAndBoundParameters() throws Exception {
        Instant future = Instant.now().plusSeconds(3600);

        JsonNode expiredSeller = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        UUID expiredSellerId = UUID.fromString(expiredSeller.get("sellerId").asString());
        UUID expiredSessionId = UUID.randomUUID();
        UUID expiredTokenId = UUID.randomUUID();
        sessionRepository.saveAndFlush(new SellerRefreshSessionEntity(
                expiredTokenId,
                expiredSessionId,
                expiredSellerId,
                0L,
                Instant.now().minusSeconds(60),
                Instant.now().minusSeconds(120)
        ));
        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                expiredSellerId,
                                expiredSessionId,
                                expiredTokenId,
                                UUID.randomUUID(),
                                future
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        JsonNode seller = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        UUID sellerId = UUID.fromString(seller.get("sellerId").asString());
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        createSession(sellerId.toString(), sessionId, tokenId, 0L, future);
        SellerEntity sellerEntity = sellerRepository.findById(sellerId).orElseThrow();
        sellerEntity.changePassword(
                passwordEncoder.encode("changed123"),
                Instant.now()
        );
        sellerRepository.saveAndFlush(sellerEntity);

        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                sessionId,
                                tokenId,
                                UUID.randomUUID(),
                                future
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        assertNotNull(sessionRepository.findByTokenId(tokenId).orElseThrow().getRevokedAt());
        assertAuthState(sellerId.toString(), sessionId, 0L, false);

        UUID missingTokenId = UUID.randomUUID();
        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                sessionId,
                                missingTokenId,
                                UUID.randomUUID(),
                                future
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));

        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                sellerId,
                                sessionId,
                                missingTokenId,
                                UUID.randomUUID(),
                                Instant.now().minusSeconds(10)
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        JsonNode mismatchSeller = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        String mismatchSellerId = mismatchSeller.get("sellerId").asString();
        UUID mismatchSessionId = UUID.randomUUID();
        UUID mismatchTokenId = UUID.randomUUID();
        createSession(mismatchSellerId, mismatchSessionId, mismatchTokenId, 0L, future);
        mockMvc.perform(post("/v1/sellers/auth-sessions/rotate")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","oldTokenId":"%s","newTokenId":"%s","authVersion":0,"newExpiresAt":"%s"}
                                """.formatted(
                                mismatchSellerId,
                                UUID.randomUUID(),
                                mismatchTokenId,
                                UUID.randomUUID(),
                                future
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));
    }

    @Test
    void revokesAuthSessionIdempotently() throws Exception {
        JsonNode created = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        String sellerId = created.get("sellerId").asString();
        UUID sessionId = UUID.randomUUID();
        UUID tokenA = UUID.randomUUID();
        UUID tokenB = UUID.randomUUID();
        Instant expiresAt = Instant.now().plusSeconds(3600);
        createSession(sellerId, sessionId, tokenA, 0L, expiresAt);
        createSession(sellerId, sessionId, tokenB, 0L, expiresAt);
        assertAuthState(sellerId, sessionId, 0L, true);

        mockMvc.perform(post("/v1/sellers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s"}
                                """.formatted(sellerId, sessionId)))
                .andExpect(status().isNoContent());

        assertNotNull(sessionRepository.findByTokenId(tokenA).orElseThrow().getRevokedAt());
        assertNotNull(sessionRepository.findByTokenId(tokenB).orElseThrow().getRevokedAt());
        assertAuthState(sellerId, sessionId, 0L, false);

        mockMvc.perform(post("/v1/sellers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s"}
                                """.formatted(sellerId, sessionId)))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/v1/sellers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s"}
                                """.formatted(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isNoContent());
    }

    @Test
    void reportsAuthStateForActiveInactiveExpiredRevokedAndVersionMismatch()
            throws Exception {
        UUID unknownSellerId = UUID.randomUUID();
        assertAuthState(unknownSellerId.toString(), UUID.randomUUID(), 0L, false);

        JsonNode created = createSeller(uniqueEmail(), DEFAULT_PASSWORD);
        String sellerId = created.get("sellerId").asString();
        UUID sellerUuid = UUID.fromString(sellerId);
        UUID sessionId = UUID.randomUUID();
        UUID tokenId = UUID.randomUUID();
        assertAuthState(sellerId, sessionId, 0L, false);

        Instant future = Instant.now().plusSeconds(3600);
        createSession(sellerId, sessionId, tokenId, 0L, future);
        assertAuthState(sellerId, sessionId, 0L, true);
        assertAuthState(sellerId, UUID.randomUUID(), 0L, false);
        assertAuthState(sellerId, sessionId, 1L, false);

        UUID expiredSessionId = UUID.randomUUID();
        sessionRepository.saveAndFlush(new SellerRefreshSessionEntity(
                UUID.randomUUID(),
                expiredSessionId,
                sellerUuid,
                0L,
                Instant.now().minusSeconds(5),
                Instant.now().minusSeconds(10)
        ));
        assertAuthState(sellerId, expiredSessionId, 0L, false);

        mockMvc.perform(post("/v1/sellers/auth-sessions/revoke")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s"}
                                """.formatted(sellerId, sessionId)))
                .andExpect(status().isNoContent());
        assertAuthState(sellerId, sessionId, 0L, false);

        UUID activeSessionId = UUID.randomUUID();
        sessionRepository.saveAndFlush(new SellerRefreshSessionEntity(
                UUID.randomUUID(),
                activeSessionId,
                sellerUuid,
                0L,
                Instant.now().plusSeconds(3600),
                Instant.now()
        ));
        assertAuthState(sellerId, activeSessionId, 0L, true);

        SellerEntity sellerEntity = sellerRepository.findById(sellerUuid).orElseThrow();
        sellerEntity.changePassword(passwordEncoder.encode("changed123"), Instant.now());
        sellerRepository.saveAndFlush(sellerEntity);
        assertAuthState(sellerId, activeSessionId, 0L, false);
    }

    @Test
    void createsAndFindsSellerWithPlusTaggedEmailUsingEncodedQuery() throws Exception {
        String email = "shop+tag-" + UUID.randomUUID() + "@example.com";
        JsonNode created = createSeller(email);
        String sellerId = created.get("sellerId").asString();

        String encodedEmail = email.replace("+", "%2B").replace("@", "%40");
        mockMvc.perform(get(URI.create("/v1/sellers/by-email?email=" + encodedEmail))
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.email").value(email));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", email))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void findsSellerByNormalizedEmail() throws Exception {
        String email = uniqueEmail();
        JsonNode created = createSeller(email);
        String sellerId = created.get("sellerId").asString();

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "  " + email.toUpperCase() + "  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId))
                .andExpect(jsonPath("$.email").value(email));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", uniqueEmail()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("seller_not_found"));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "not-an-email"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "a".repeat(309) + "@example.com"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH)
                        .param("email", "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/v1/sellers/by-email")
                        .param("email", email))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
    }

    @Test
    void exposesHealthWithoutAuthorization() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void rejectsMissingEmailParameter() throws Exception {
        mockMvc.perform(get("/v1/sellers/by-email")
                        .header("Authorization", AUTH))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsDeleteSeller() throws Exception {
        mockMvc.perform(delete("/v1/sellers/{sellerId}", SEEDED_SELLER_ID)
                        .header("Authorization", AUTH))
                .andExpect(status().isMethodNotAllowed());
    }

    private JsonNode createSeller(String email) throws Exception {
        return createSeller(email, DEFAULT_PASSWORD);
    }

    private JsonNode createSeller(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/v1/sellers")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Created Shop","email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isCreated())
                .andReturn();
        return jsonMapper.readTree(result.getResponse().getContentAsString());
    }

    private void createSession(
            String sellerId,
            UUID sessionId,
            UUID tokenId,
            long authVersion,
            Instant expiresAt
    ) throws Exception {
        mockMvc.perform(post("/v1/sellers/auth-sessions")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","tokenId":"%s","authVersion":%d,"expiresAt":"%s"}
                                """.formatted(sellerId, sessionId, tokenId, authVersion, expiresAt)))
                .andExpect(status().isNoContent());
    }

    private void assertAuthState(
            String sellerId,
            UUID sessionId,
            long authVersion,
            boolean active
    ) throws Exception {
        mockMvc.perform(post("/v1/sellers/auth-state")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sellerId":"%s","sessionId":"%s","authVersion":%d}
                                """.formatted(sellerId, sessionId, authVersion)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(active));
    }

    private String uniqueEmail() {
        return "test-" + UUID.randomUUID() + "@example.com";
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
