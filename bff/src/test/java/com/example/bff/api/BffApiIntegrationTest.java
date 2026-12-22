package com.example.bff.api;

import com.example.bff.security.AuthCookieService;
import com.example.bff.security.JwtTokenService;
import com.example.bff.security.SessionService;
import com.example.bff.support.StubHttpServer;
import com.example.bff.support.StubHttpServer.Response;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BffApiIntegrationTest {

    private static final StubHttpServer CUSTOMER = StubHttpServer.start();
    private static final StubHttpServer SELLER = StubHttpServer.start();
    private static final StubHttpServer PRODUCT = StubHttpServer.start();
    private static final StubHttpServer ORDER = StubHttpServer.start();
    private static final StubHttpServer PAYMENT = StubHttpServer.start();
    private static final StubHttpServer NOTIFICATION = StubHttpServer.start();
    private static final StubHttpServer CART = StubHttpServer.start();
    private static final StubHttpServer MEDIA = StubHttpServer.start();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final UUID COFFEE_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID SELLER_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");

    @DynamicPropertySource
    static void upstreamProperties(DynamicPropertyRegistry registry) {
        registry.add("app.upstream.customer.base-url", CUSTOMER::baseUrl);
        registry.add("app.upstream.seller.base-url", SELLER::baseUrl);
        registry.add("app.upstream.product.base-url", PRODUCT::baseUrl);
        registry.add("app.upstream.order.base-url", ORDER::baseUrl);
        registry.add("app.upstream.payment.base-url", PAYMENT::baseUrl);
        registry.add("app.upstream.notification.base-url", NOTIFICATION::baseUrl);
        registry.add("app.upstream.cart.base-url", CART::baseUrl);
        registry.add("app.upstream.media.base-url", MEDIA::baseUrl);
        registry.add("app.bff.allowed-origins", () -> "http://localhost:5173");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private JwtTokenService jwtTokenService;

    @BeforeEach
    void resetStubs() {
        CUSTOMER.reset();
        SELLER.reset();
        PRODUCT.reset();
        ORDER.reset();
        PAYMENT.reset();
        NOTIFICATION.reset();
        CART.reset();
        MEDIA.reset();
        MEDIA.handle(request -> Response.ok("[]"));
        CUSTOMER.handle(withActiveAuthState("customers", request ->
                new Response(404, problem("customer_not_found", "Customer not found"))));
        SELLER.handle(withActiveAuthState("sellers", request ->
                new Response(404, problem("seller_not_found", "Seller not found"))));
    }

    @AfterAll
    static void stopStubs() {
        CUSTOMER.close();
        SELLER.close();
        PRODUCT.close();
        ORDER.close();
        PAYMENT.close();
        NOTIFICATION.close();
        CART.close();
        MEDIA.close();
    }

    @Test
    void registersLoginReadsProfileAndLogsOutThroughCustomerService() throws Exception {
        UUID customerId = UUID.randomUUID();
        long authVersion = 3L;
        String customer = customerJson(customerId, "alice@example.com", "Alice");
        String auth = customerAuthJson(customerId, "alice@example.com", "Alice", authVersion);
        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/customers")) {
                return Response.created(customer);
            }
            if (route.equals("POST /v1/customers/authenticate")) {
                JsonNode body = JSON.readTree(request.body());
                assertEquals("alice@example.com", body.get("email").asString());
                assertEquals("secret123", body.get("password").asString());
                return Response.ok(auth);
            }
            if (route.equals("POST /v1/customers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/customers/auth-sessions/revoke")) {
                return new Response(204, "");
            }
            if (route.equals("GET /v1/customers/" + customerId)) {
                return Response.ok(customer);
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));

        MvcResult registered = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_refresh_token=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=Lax")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/api/auth")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.not(containsString("bff_session"))))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtTokenService.accessTtl().toSeconds()))
                .andExpect(jsonPath("$.customer.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.customer.email").value("alice@example.com"))
                .andExpect(jsonPath("$.customer.name").value("Alice"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.customer.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.customer.authVersion").doesNotExist())
                .andReturn();
        assertRefreshCookie(registered, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);

        StubHttpServer.Request createRequest = CUSTOMER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/customers"))
                .findFirst()
                .orElseThrow();
        assertEquals("Bearer local-dev-token", createRequest.header("authorization"));
        JsonNode createBody = JSON.readTree(createRequest.body());
        assertEquals("alice@example.com", createBody.get("email").asString());
        assertEquals("Alice", createBody.get("name").asString());
        assertEquals("secret123", createBody.get("password").asString());

        StubHttpServer.Request authSessionRequest = CUSTOMER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/customers/auth-sessions"))
                .findFirst()
                .orElseThrow();
        assertEquals("Bearer local-dev-token", authSessionRequest.header("authorization"));
        JsonNode authSessionBody = JSON.readTree(authSessionRequest.body());
        UUID sessionId = UUID.fromString(authSessionBody.get("sessionId").asString());
        UUID refreshTokenId = UUID.fromString(authSessionBody.get("tokenId").asString());
        assertEquals(customerId.toString(), authSessionBody.get("customerId").asString());
        assertEquals(authVersion, authSessionBody.get("authVersion").asLong());
        assertTrue(Instant.parse(authSessionBody.get("expiresAt").asString()).isAfter(Instant.now()));

        JsonNode registeredBody = JSON.readTree(registered.getResponse().getContentAsString());
        String accessToken = registeredBody.get("accessToken").asString();
        String refreshToken = cookieValue(registered, AuthCookieService.REFRESH_COOKIE);
        Jwt accessJwt = jwtTokenService.accessTokenDecoder().decode(accessToken);
        assertEquals(JwtTokenService.ISSUER, accessJwt.getClaimAsString("iss"));
        assertEquals(customerId.toString(), accessJwt.getSubject());
        assertEquals("customer", accessJwt.getClaimAsString("role"));
        assertEquals("access", accessJwt.getClaimAsString("typ"));
        assertEquals(sessionId.toString(), accessJwt.getClaimAsString("sid"));
        assertEquals(authVersion, ((Number) accessJwt.getClaim("ver")).longValue());
        JwtTokenService.RefreshClaims refreshClaims = jwtTokenService.parseRefreshToken(refreshToken);
        assertEquals(customerId, refreshClaims.subjectId());
        assertEquals("customer", refreshClaims.role());
        assertEquals(sessionId, refreshClaims.sessionId());
        assertEquals(refreshTokenId, refreshClaims.tokenId());
        assertEquals(authVersion, refreshClaims.authVersion());

        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.authVersion").doesNotExist());
        StubHttpServer.Request authStateRequest = CUSTOMER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/customers/auth-state"))
                .findFirst()
                .orElseThrow();
        assertEquals("Bearer local-dev-token", authStateRequest.header("authorization"));
        JsonNode authStateBody = JSON.readTree(authStateRequest.body());
        assertEquals(customerId.toString(), authStateBody.get("customerId").asString());
        assertEquals(sessionId.toString(), authStateBody.get("sessionId").asString());
        assertEquals(authVersion, authStateBody.get("authVersion").asLong());

        MvcResult loggedIn = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_refresh_token=")))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.customer.customerId").value(customerId.toString()))
                .andReturn();
        assertRefreshCookie(loggedIn, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        StubHttpServer.Request loginAuthSession = CUSTOMER.lastRequest();
        assertEquals("POST", loginAuthSession.method());
        assertEquals("/v1/customers/auth-sessions", loginAuthSession.path());
        JsonNode loginAuthBody = JSON.readTree(loginAuthSession.body());
        UUID loginSessionId = UUID.fromString(loginAuthBody.get("sessionId").asString());
        String loginRefresh = cookieValue(loggedIn, AuthCookieService.REFRESH_COOKIE);

        int revokesBefore = countRequests(CUSTOMER, "POST", "/v1/customers/auth-sessions/revoke");
        MvcResult loggedOut = mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, loginRefresh)))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(loggedOut, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        StubHttpServer.Request revokeRequest = CUSTOMER.lastRequest();
        assertEquals("POST", revokeRequest.method());
        assertEquals("/v1/customers/auth-sessions/revoke", revokeRequest.path());
        JsonNode revokeBody = JSON.readTree(revokeRequest.body());
        assertEquals(customerId.toString(), revokeBody.get("customerId").asString());
        assertEquals(loginSessionId.toString(), revokeBody.get("sessionId").asString());
        assertEquals(revokesBefore + 1, countRequests(CUSTOMER, "POST", "/v1/customers/auth-sessions/revoke"));

        MvcResult loggedOutWithoutCookie = mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(loggedOutWithoutCookie, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        MvcResult loggedOutWithInvalidCookie = mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, "not-a-refresh-token")))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(loggedOutWithInvalidCookie, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        assertEquals(revokesBefore + 1, countRequests(CUSTOMER, "POST", "/v1/customers/auth-sessions/revoke"));

        mockMvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        int requestsBeforeValidation = CUSTOMER.requests().size();
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","name":"Alice"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","name":"Alice","password":"12345"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","name":"Alice","password":"%s"}
                                """.formatted("x".repeat(73))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(requestsBeforeValidation, CUSTOMER.requests().size());

        CUSTOMER.handle(request -> new Response(
                409,
                problem("duplicate_email", "Email already exists")
        ));
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_email"));

        CUSTOMER.handle(request -> new Response(
                401,
                problem("invalid_credentials", "Invalid email or password")
        ));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"wrong-password"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void logsInCustomerAndSellerWithPlusInEmail() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        String customerEmail = "alice+tag@example.com";
        String sellerEmail = "shop+seller@example.com";
        String customer = customerJson(customerId, customerEmail, "Alice");
        String customerAuth = customerAuthJson(customerId, customerEmail, "Alice", 0L);
        String sellerAuth = sellerAuthJson(sellerId, "Demo Seller", sellerEmail, 0L);
        AtomicReference<String> authenticatedCustomerEmail = new AtomicReference<>();
        AtomicReference<String> authenticatedSellerEmail = new AtomicReference<>();
        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/customers")) {
                return Response.created(customer);
            }
            if (route.equals("POST /v1/customers/authenticate")) {
                JsonNode body = JSON.readTree(request.body());
                authenticatedCustomerEmail.set(body.get("email").asString());
                assertEquals("secret123", body.get("password").asString());
                if (!customerEmail.equals(body.get("email").asString())) {
                    return new Response(400, problem("validation_error", "Must be a well-formed email address"));
                }
                return Response.ok(customerAuth);
            }
            if (route.equals("POST /v1/customers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/customers/auth-sessions/revoke")) {
                return new Response(204, "");
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));
        SELLER.handle(withActiveAuthState("sellers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/sellers/authenticate")) {
                JsonNode body = JSON.readTree(request.body());
                authenticatedSellerEmail.set(body.get("email").asString());
                assertEquals("seller-secret", body.get("password").asString());
                if (!sellerEmail.equals(body.get("email").asString())) {
                    return new Response(400, problem("validation_error", "Must be a well-formed email address"));
                }
                return Response.ok(sellerAuth);
            }
            if (route.equals("POST /v1/sellers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/sellers/auth-sessions/revoke")) {
                return new Response(204, "");
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        }));

        MvcResult registered = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice+tag@example.com","name":"Alice","password":"secret123"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_refresh_token=")))
                .andExpect(jsonPath("$.customer.email").value(customerEmail))
                .andReturn();
        assertEquals(customerEmail, authenticatedCustomerEmail.get());

        mockMvc.perform(post("/api/auth/logout")
                        .cookie(new Cookie(
                                AuthCookieService.REFRESH_COOKIE,
                                cookieValue(registered, AuthCookieService.REFRESH_COOKIE)
                        )))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice+tag@example.com","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_refresh_token=")))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.customer.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.customer.email").value(customerEmail));
        assertEquals(customerEmail, authenticatedCustomerEmail.get());
        assertTrue(CUSTOMER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/customers/by-email")));

        MvcResult sellerLoggedIn = mockMvc.perform(post("/api/seller/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"shop+seller@example.com","password":"seller-secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.SET_COOKIE,
                        containsString("bff_seller_refresh_token=")
                ))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/api/seller/auth")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.not(containsString("bff_seller_session"))))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.seller.sellerId").value(sellerId.toString()))
                .andExpect(jsonPath("$.seller.email").value(sellerEmail))
                .andReturn();
        assertRefreshCookie(
                sellerLoggedIn,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        assertEquals(sellerEmail, authenticatedSellerEmail.get());
        assertTrue(SELLER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/sellers/by-email")));
        String sellerAccessToken = JSON.readTree(sellerLoggedIn.getResponse().getContentAsString())
                .get("accessToken")
                .asString();
        Jwt sellerJwt = jwtTokenService.accessTokenDecoder().decode(sellerAccessToken);
        assertEquals(sellerId.toString(), sellerJwt.getSubject());
        assertEquals("seller", sellerJwt.getClaimAsString("role"));
        assertEquals("access", sellerJwt.getClaimAsString("typ"));
    }

    @Test
    void proxiesCatalogSearchAndSortWithUnifiedErrors() throws Exception {
        UUID productId = UUID.randomUUID();
        String product = productJson(productId);
        String page = """
                {"items":[%s],"page":1,"size":5,"totalElements":1,"totalPages":1}
                """.formatted(product);
        PRODUCT.handle(request -> {
            if (request.method().equals("GET") && request.path().equals("/api/products")) {
                return Response.ok(page);
            }
            if (request.method().equals("GET") && request.path().equals("/api/products/" + productId)) {
                return Response.ok(product);
            }
            return new Response(404, problem("product_not_found", "Product not found"));
        });

        mockMvc.perform(get("/api/products")
                        .param("q", "cof")
                        .param("sort", "price")
                        .param("direction", "asc")
                        .param("page", "1")
                        .param("size", "5")
                        .param("active", "true")
                        .param("sellerId", SELLER_ID.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(productId.toString()))
                .andExpect(jsonPath("$.items[0].name").value("Coffee"))
                .andExpect(jsonPath("$.items[0].stockVersion").doesNotExist())
                .andExpect(jsonPath("$.items[0].version").doesNotExist())
                .andExpect(jsonPath("$.items[0].lowStockThreshold").doesNotExist());
        StubHttpServer.Request listRequest = PRODUCT.lastRequest();
        assertEquals("cof", listRequest.query().get("q"));
        assertEquals("price", listRequest.query().get("sort"));
        assertEquals("asc", listRequest.query().get("direction"));
        assertEquals("1", listRequest.query().get("page"));
        assertEquals("5", listRequest.query().get("size"));
        assertEquals("true", listRequest.query().get("active"));
        assertEquals(SELLER_ID.toString(), listRequest.query().get("sellerId"));

        mockMvc.perform(get("/api/products/{productId}", productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("COFFEE"))
                .andExpect(jsonPath("$.availableQuantity").value(100))
                .andExpect(jsonPath("$.stockVersion").doesNotExist());

        PRODUCT.handle(request -> new Response(400, problem("validation_error", "sort must be valid")));
        mockMvc.perform(get("/api/products").param("sort", "bogus"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        PRODUCT.handle(request -> new Response(404, problem("product_not_found", "Product not found")));
        mockMvc.perform(get("/api/products/{productId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));

        PRODUCT.handle(request -> new Response(503, "{\"error\":\"down\"}"));
        mockMvc.perform(get("/api/products/{productId}", productId))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("upstream_error"));

        mockMvc.perform(get("/api/products").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    @Test
    void bindsHostedProviderTokenAndManagesWallet() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        String method = paymentMethodJson(paymentMethodId, customerId, "ACTIVE", true);
        PAYMENT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /api/payment-methods")) {
                assertEquals("bind-key-1", request.header("idempotency-key"));
                assertTrue(request.body().contains(customerId.toString()));
                assertTrue(request.body().contains("pm_token_1"));
                assertTrue(request.body().contains("2026-12"));
                assertTrue(request.body().contains("UNSCHEDULED"));
                return Response.created(method);
            }
            if (route.equals("GET /api/payment-methods")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return Response.ok("[" + method + "]");
            }
            if (route.equals("GET /api/payment-methods/" + paymentMethodId)) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return Response.ok(method);
            }
            if (route.equals("POST /api/payment-methods/" + paymentMethodId + "/default")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return Response.ok(paymentMethodJson(paymentMethodId, customerId, "ACTIVE", true));
            }
            if (route.equals("DELETE /api/payment-methods/" + paymentMethodId)) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return new Response(204, "");
            }
            return new Response(404, "{\"error\":\"not_found\",\"message\":\"Not found\"}");
        });

        String session = customerToken(customerId);
        mockMvc.perform(post("/api/payment-methods")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "bind-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"providerPaymentMethodId":"pm_token_1"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.isDefault").value(true))
                .andExpect(jsonPath("$.customerId").doesNotExist())
                .andExpect(jsonPath("$.mandateId").doesNotExist())
                .andExpect(jsonPath("$.nextAction").doesNotExist());

        mockMvc.perform(get("/api/payment-methods").header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(paymentMethodId.toString()))
                .andExpect(jsonPath("$[0].customerId").doesNotExist());

        mockMvc.perform(get("/api/payment-methods/{id}", paymentMethodId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.last4").value("4242"));

        mockMvc.perform(post("/api/payment-methods/{id}/default", paymentMethodId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDefault").value(true));

        mockMvc.perform(delete("/api/payment-methods/{id}", paymentMethodId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isNoContent());

        int paymentRequests = PAYMENT.requests().size();
        mockMvc.perform(post("/api/payment-methods")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"providerPaymentMethodId":"pm_token_1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(paymentRequests, PAYMENT.requests().size());

        mockMvc.perform(post("/api/payment-methods")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "x".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"providerPaymentMethodId":"pm_token_1"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(paymentRequests, PAYMENT.requests().size());

        mockMvc.perform(post("/api/payment-methods")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "raw-card-attempt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"card":{"number":"4242424242424242","expMonth":12,"expYear":2030,"cvv":"123","holder":"JOHN DOE"}}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(paymentRequests, PAYMENT.requests().size());
    }

    @Test
    void createsListsAndAggregatesOrdersWithSessionCustomer() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();
        UUID foreignCustomerId = UUID.randomUUID();
        String order = orderJson(orderId, customerId, paymentMethodId, "PENDING");
        String payment = paymentJson(paymentId, orderId, customerId, "PROCESSING");
        String notification = notificationJson(
                notificationId,
                orderId,
                customerId,
                "ACCEPTED",
                null
        );
        ORDER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /api/orders")) {
                assertEquals("order-key-1", request.header("idempotency-key"));
                assertTrue(request.body().contains(customerId.toString()));
                assertFalse(request.body().contains(foreignCustomerId.toString()));
                assertTrue(request.body().contains(paymentMethodId.toString()));
                assertTrue(request.body().contains(productId.toString()));
                return Response.created(order);
            }
            if (route.equals("GET /api/orders")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                assertEquals("PENDING", request.query().get("status"));
                assertEquals("0", request.query().get("page"));
                assertEquals("20", request.query().get("size"));
                return Response.ok(orderPageJson(orderId, customerId, paymentMethodId));
            }
            if (route.equals("GET /api/orders/" + orderId)) {
                return Response.ok(order);
            }
            return new Response(404, problem("order_not_found", "Order not found"));
        });
        PAYMENT.handle(request -> Response.ok(payment));
        NOTIFICATION.handle(request -> {
            assertEquals("GET", request.method());
            assertEquals(customerId.toString(), request.query().get("customerId"));
            assertEquals(orderId.toString(), request.query().get("orderId"));
            return Response.ok(notificationPageJson(notification));
        });
        CART.handle(request -> {
            assertEquals("DELETE", request.method());
            assertEquals("/v1/customers/" + customerId + "/cart", request.path());
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            return Response.ok(cartSnapshotJson(customerId, null, "", 0, null));
        });

        String session = customerToken(customerId);
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "order-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": "%s",
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 2}]
                                }
                                """.formatted(foreignCustomerId, paymentMethodId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(orderId.toString()));
        assertEquals(1, CART.requests().size());

        mockMvc.perform(get("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(orderId.toString()));

        mockMvc.perform(get("/api/orders/{orderId}", orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.id").value(orderId.toString()))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.gatewayReference").doesNotExist())
                .andExpect(jsonPath("$.payment.lastError").doesNotExist())
                .andExpect(jsonPath("$.payment.attemptCount").doesNotExist())
                .andExpect(jsonPath("$.payment.reconciliationAttemptCount").doesNotExist())
                .andExpect(jsonPath("$.notifications[0].id").value(notificationId.toString()))
                .andExpect(jsonPath("$.notifications[0].customerId").doesNotExist())
                .andExpect(jsonPath("$.notifications[0].paymentId").doesNotExist())
                .andExpect(jsonPath("$.notifications[0].lastError").doesNotExist())
                .andExpect(jsonPath("$.notifications[0].attemptCount").doesNotExist());

        ORDER.handle(request -> new Response(200, order));
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "order-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 2}]
                                }
                                """.formatted(paymentMethodId, productId)))
                .andExpect(status().isOk());
        assertEquals(1, CART.requests().size());

        PAYMENT.handle(request -> new Response(
                404,
                "{\"error\":\"not_found\",\"message\":\"Payment for order was not found\"}"
        ));
        mockMvc.perform(get("/api/orders/{orderId}", orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment").value(nullValue()));

        int orderRequests = ORDER.requests().size();
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 2}]
                                }
                                """.formatted(paymentMethodId, productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(orderRequests, ORDER.requests().size());
        assertEquals(1, CART.requests().size());

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "x".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 2}]
                                }
                                """.formatted(paymentMethodId, productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(orderRequests, ORDER.requests().size());
        assertEquals(1, CART.requests().size());

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "bad-order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 0}]
                                }
                                """.formatted(paymentMethodId, productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(orderRequests, ORDER.requests().size());
        assertEquals(1, CART.requests().size());

        UUID foreignOrderId = UUID.randomUUID();
        ORDER.handle(request -> Response.ok(orderJson(
                foreignOrderId,
                UUID.randomUUID(),
                paymentMethodId,
                "PENDING"
        )));
        mockMvc.perform(get("/api/orders/{orderId}", foreignOrderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("order_not_found"));

        CART.handle(request -> new Response(500, "{\"error\":\"internal_error\",\"message\":\"boom\"}"));
        ORDER.handle(request -> Response.created(order));
        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "order-key-2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "paymentMethodId": "%s",
                                  "currency": "USD",
                                  "items": [{"productId": "%s", "quantity": 2}]
                                }
                                """.formatted(paymentMethodId, productId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(orderId.toString()));
        assertEquals(2, CART.requests().size());
    }

    @Test
    void clearsCartOnlyWhenOrderIsActuallyCreated() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        String order = orderJson(orderId, customerId, paymentMethodId, "PENDING");
        int[] orderCalls = {0};
        ORDER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /api/orders")) {
                assertEquals("replay-key", request.header("idempotency-key"));
                orderCalls[0]++;
                return orderCalls[0] == 1 ? Response.created(order) : Response.ok(order);
            }
            return new Response(404, problem("order_not_found", "Order not found"));
        });
        CART.handle(request -> {
            assertEquals("DELETE", request.method());
            assertEquals("/v1/customers/" + customerId + "/cart", request.path());
            return Response.ok(cartSnapshotJson(customerId, null, "", 0, null));
        });
        String session = customerToken(customerId);
        String body = """
                {
                  "paymentMethodId": "%s",
                  "currency": "USD",
                  "items": [{"productId": "%s", "quantity": 2}]
                }
                """.formatted(paymentMethodId, productId);

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "replay-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(orderId.toString()));
        assertEquals(1, CART.requests().size());

        mockMvc.perform(post("/api/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .header("Idempotency-Key", "replay-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId.toString()));
        assertEquals(2, orderCalls[0]);
        assertEquals(1, CART.requests().size());
    }

    @Test
    void normalizesClientPaymentStatusAndFailureReason() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID paymentMethodId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        String order = orderJson(orderId, customerId, paymentMethodId, "PENDING");
        ORDER.handle(request -> Response.ok(order));
        NOTIFICATION.handle(request -> Response.ok("""
                {"items":[],"page":0,"size":100,"totalElements":0,"totalPages":0}
                """));
        String session = customerToken(customerId);

        record Scenario(
                String upstreamStatus,
                String declineCode,
                String expectedStatus,
                String expectedReason
        ) {
        }
        List<Scenario> scenarios = List.of(
                new Scenario("PENDING", null, "PENDING", null),
                new Scenario("SUCCEEDED", null, "SUCCEEDED", null),
                new Scenario("DECLINED", "insufficient_funds", "DECLINED", "Insufficient funds"),
                new Scenario("DECLINED", "do_not_honor", "DECLINED", "Payment was declined"),
                new Scenario("FAILED", null, "FAILED", "Payment could not be processed"),
                new Scenario("MANUAL_RECONCILIATION_REQUIRED", null, "PENDING", null),
                new Scenario("RECONCILIATION_REQUIRED", null, "PENDING", null),
                new Scenario("PROCESSING", null, "PENDING", null)
        );
        for (Scenario scenario : scenarios) {
            String payment = paymentJson(
                    paymentId,
                    orderId,
                    customerId,
                    scenario.upstreamStatus(),
                    scenario.declineCode()
            );
            PAYMENT.handle(request -> Response.ok(payment));
            var result = mockMvc.perform(get("/api/orders/{orderId}", orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.payment.status").value(scenario.expectedStatus()))
                    .andExpect(jsonPath("$.payment.customerId").doesNotExist())
                    .andExpect(jsonPath("$.payment.paymentMethodId").doesNotExist())
                    .andExpect(jsonPath("$.payment.declineCode").doesNotExist())
                    .andExpect(jsonPath("$.payment.gatewayReference").doesNotExist())
                    .andExpect(jsonPath("$.payment.lastError").doesNotExist())
                    .andExpect(jsonPath("$.payment.attemptCount").doesNotExist())
                    .andExpect(jsonPath("$.payment.reconciliationAttemptCount").doesNotExist())
                    .andExpect(jsonPath("$.payment.manualRetryCount").doesNotExist())
                    .andExpect(jsonPath("$.payment.manualReconciliationSince").doesNotExist());
            if (scenario.expectedReason() == null) {
                result.andExpect(jsonPath("$.payment.failureReason").value(nullValue()));
            } else {
                result.andExpect(jsonPath("$.payment.failureReason").value(scenario.expectedReason()));
            }
        }

        PAYMENT.handle(request -> Response.ok(paymentJson(
                paymentId,
                orderId,
                customerId,
                "SUCCEEDED"
        )));
        NOTIFICATION.handle(request -> Response.ok("""
                {"items":null,"page":0,"size":100,"totalElements":0,"totalPages":0}
                """));
        mockMvc.perform(get("/api/orders/{orderId}", orderId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.notifications.length()").value(0));
    }

    @Test
    void returnsEnrichedCartWithCatalogAvailability() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        UUID inactiveId = UUID.randomUUID();
        UUID outOfStockId = UUID.randomUUID();
        UUID lowStockId = UUID.randomUUID();
        String snapshot = cartSnapshotJson(
                customerId,
                "USD",
                String.join(
                        ",",
                        cartItemJson(COFFEE_ID, 2),
                        cartItemJson(missingId, 1),
                        cartItemJson(inactiveId, 1),
                        cartItemJson(outOfStockId, 1),
                        cartItemJson(lowStockId, 3)
                ),
                8,
                "2026-01-02T00:00:00Z"
        );
        CART.handle(request -> {
            assertEquals("GET", request.method());
            assertEquals("/v1/customers/" + customerId + "/cart", request.path());
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            return Response.ok(snapshot);
        });
        PRODUCT.handle(request -> {
            assertEquals("POST", request.method());
            assertEquals("/api/products/lookup", request.path());
            for (UUID productId : List.of(COFFEE_ID, missingId, inactiveId, outOfStockId, lowStockId)) {
                assertTrue(request.body().contains(productId.toString()));
            }
            return Response.ok("""
                    {"items":[%s,%s,%s,%s]}
                    """.formatted(
                    productJson(COFFEE_ID, "USD", true, 100),
                    productJson(inactiveId, "USD", false, 100),
                    productJson(outOfStockId, "USD", true, 0),
                    productJson(lowStockId, "USD", true, 1)
            ));
        });

        mockMvc.perform(get("/api/cart")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken(customerId))
                        .param("customerId", UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").doesNotExist())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.updatedAt").value("2026-01-02T00:00:00Z"))
                .andExpect(jsonPath("$.totalQuantity").value(8))
                .andExpect(jsonPath("$.totalAmount").value(42.5))
                .andExpect(jsonPath("$.items.length()").value(5))
                .andExpect(jsonPath("$.items[0].productId").value(COFFEE_ID.toString()))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.items[0].available").value(true))
                .andExpect(jsonPath("$.items[0].unavailableReason").value(nullValue()))
                .andExpect(jsonPath("$.items[0].lineTotal").value(42.5))
                .andExpect(jsonPath("$.items[0].product.name").value("Coffee"))
                .andExpect(jsonPath("$.items[0].product.unitPrice").value(21.25))
                .andExpect(jsonPath("$.items[0].product.stockVersion").doesNotExist())
                .andExpect(jsonPath("$.items[0].product.version").doesNotExist())
                .andExpect(jsonPath("$.items[0].product.lowStockThreshold").doesNotExist())
                .andExpect(jsonPath("$.items[0].product.createdAt").doesNotExist())
                .andExpect(jsonPath("$.items[0].addedAt").doesNotExist())
                .andExpect(jsonPath("$.items[0].updatedAt").doesNotExist())
                .andExpect(jsonPath("$.items[1].productId").value(missingId.toString()))
                .andExpect(jsonPath("$.items[1].available").value(false))
                .andExpect(jsonPath("$.items[1].unavailableReason").value("product_not_found"))
                .andExpect(jsonPath("$.items[1].product").value(nullValue()))
                .andExpect(jsonPath("$.items[1].lineTotal").value(nullValue()))
                .andExpect(jsonPath("$.items[2].productId").value(inactiveId.toString()))
                .andExpect(jsonPath("$.items[2].available").value(false))
                .andExpect(jsonPath("$.items[2].unavailableReason").value("product_inactive"))
                .andExpect(jsonPath("$.items[2].product.active").value(false))
                .andExpect(jsonPath("$.items[2].lineTotal").value(nullValue()))
                .andExpect(jsonPath("$.items[3].productId").value(outOfStockId.toString()))
                .andExpect(jsonPath("$.items[3].available").value(false))
                .andExpect(jsonPath("$.items[3].unavailableReason").value("out_of_stock"))
                .andExpect(jsonPath("$.items[3].product.availableQuantity").value(0))
                .andExpect(jsonPath("$.items[3].lineTotal").value(nullValue()))
                .andExpect(jsonPath("$.items[4].productId").value(lowStockId.toString()))
                .andExpect(jsonPath("$.items[4].quantity").value(3))
                .andExpect(jsonPath("$.items[4].available").value(false))
                .andExpect(jsonPath("$.items[4].unavailableReason").value("insufficient_stock"))
                .andExpect(jsonPath("$.items[4].product.availableQuantity").value(1))
                .andExpect(jsonPath("$.items[4].lineTotal").value(nullValue()));
    }

    @Test
    void mutatesAndMergesCartUsingCatalogProducts() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID teaId = UUID.randomUUID();
        String coffee = productJson(COFFEE_ID, "USD", true, 100);
        String tea = productJson(teaId, "USD", true, 100);
        String cartPath = "/v1/customers/" + customerId + "/cart";

        PRODUCT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/products/" + COFFEE_ID)) {
                return Response.ok(coffee);
            }
            if (route.equals("POST /api/products/lookup")) {
                if (request.body().contains(teaId.toString())) {
                    return Response.ok("""
                            {"items":[%s,%s]}
                            """.formatted(coffee, tea));
                }
                return Response.ok("""
                        {"items":[%s]}
                        """.formatted(coffee));
            }
            return new Response(404, problem("product_not_found", "Product not found"));
        });
        int[] mergeCalls = {0};
        CART.handle(request -> {
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            String route = request.method() + " " + request.path();
            if (route.equals("POST " + cartPath + "/items")) {
                JsonNode body = JSON.readTree(request.body());
                assertEquals(COFFEE_ID.toString(), body.get("productId").asString());
                assertEquals(2, body.get("quantity").asInt());
                assertEquals("USD", body.get("currency").asString());
                return Response.ok(cartSnapshotJson(
                        customerId,
                        "USD",
                        cartItemJson(COFFEE_ID, 2),
                        2,
                        "2026-01-02T00:00:00Z"
                ));
            }
            if (route.equals("PUT " + cartPath + "/items/" + COFFEE_ID)) {
                JsonNode body = JSON.readTree(request.body());
                assertEquals(3, body.get("quantity").asInt());
                assertEquals("USD", body.get("currency").asString());
                assertTrue(body.get("productId") == null);
                return Response.ok(cartSnapshotJson(
                        customerId,
                        "USD",
                        cartItemJson(COFFEE_ID, 3),
                        3,
                        "2026-01-02T00:00:00Z"
                ));
            }
            if (route.equals("DELETE " + cartPath + "/items/" + COFFEE_ID)) {
                return Response.ok(cartSnapshotJson(customerId, null, "", 0, null));
            }
            if (route.equals("POST " + cartPath + "/merge")) {
                mergeCalls[0]++;
                JsonNode body = JSON.readTree(request.body());
                assertEquals("USD", body.get("currency").asString());
                assertEquals(2, body.get("items").size());
                assertEquals(COFFEE_ID.toString(), body.get("items").get(0).get("productId").asString());
                assertEquals(2, body.get("items").get(0).get("quantity").asInt());
                assertEquals(teaId.toString(), body.get("items").get(1).get("productId").asString());
                assertEquals(4, body.get("items").get(1).get("quantity").asInt());
                return Response.ok(cartSnapshotJson(
                        customerId,
                        "USD",
                        cartItemJson(COFFEE_ID, 3) + "," + cartItemJson(teaId, 4),
                        7,
                        "2026-01-02T00:00:00Z"
                ));
            }
            if (route.equals("DELETE " + cartPath)) {
                return Response.ok(cartSnapshotJson(customerId, null, "", 0, null));
            }
            return new Response(500, "{\"error\":\"unexpected\",\"message\":\"unexpected route\"}");
        });

        String session = customerToken(customerId);
        UUID otherCustomer = UUID.randomUUID();
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .param("customerId", otherCustomer.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":2}
                                """.formatted(COFFEE_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.totalQuantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(42.5))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].productId").value(COFFEE_ID.toString()))
                .andExpect(jsonPath("$.items[0].available").value(true))
                .andExpect(jsonPath("$.items[0].product.name").value("Coffee"));
        assertTrue(PRODUCT.requests().stream().anyMatch(request ->
                request.method().equals("GET")
                        && request.path().equals("/api/products/" + COFFEE_ID)
        ));

        mockMvc.perform(put("/api/cart/items/{productId}", COFFEE_ID)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":3}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalQuantity").value(3))
                .andExpect(jsonPath("$.totalAmount").value(63.75))
                .andExpect(jsonPath("$.items[0].quantity").value(3));

        mockMvc.perform(delete("/api/cart/items/{productId}", COFFEE_ID).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0.0))
                .andExpect(jsonPath("$.currency").value(nullValue()));

        String mergeBody = """
                {
                  "items": [
                    {"productId":"%s","quantity":2},
                    {"productId":"%s","quantity":4}
                  ]
                }
                """.formatted(COFFEE_ID, teaId);
        for (int call = 1; call <= 2; call++) {
            mockMvc.perform(post("/api/cart/merge")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mergeBody))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.currency").value("USD"))
                    .andExpect(jsonPath("$.totalQuantity").value(7))
                    .andExpect(jsonPath("$.totalAmount").value(148.75))
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].productId").value(COFFEE_ID.toString()))
                    .andExpect(jsonPath("$.items[0].quantity").value(3))
                    .andExpect(jsonPath("$.items[1].productId").value(teaId.toString()))
                    .andExpect(jsonPath("$.items[1].quantity").value(4));
            assertEquals(call, mergeCalls[0]);
        }

        mockMvc.perform(delete("/api/cart").header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0.0))
                .andExpect(jsonPath("$.currency").value(nullValue()));
    }

    @Test
    void rejectsUnavailableAndIncompatibleCartRequests() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID missingId = UUID.randomUUID();
        UUID inactiveId = UUID.randomUUID();
        UUID usdId = UUID.randomUUID();
        UUID eurId = UUID.randomUUID();
        String session = customerToken(customerId);
        int[] cartCalls = {0};
        CART.handle(request -> {
            cartCalls[0]++;
            return new Response(409, problem("cart_quantity_exceeded", "Quantity is too high"));
        });

        mockMvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(0, cartCalls[0]);

        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":0}
                                """.formatted(usdId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(0, cartCalls[0]);
        assertTrue(PRODUCT.requests().isEmpty());

        PRODUCT.handle(request -> new Response(404, problem("product_not_found", "Product not found")));
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1}
                                """.formatted(missingId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(0, cartCalls[0]);

        PRODUCT.handle(request -> Response.ok(productJson(inactiveId, "USD", false, 10)));
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1}
                                """.formatted(inactiveId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("product_not_available"));
        assertEquals(0, cartCalls[0]);

        mockMvc.perform(put("/api/cart/items/{productId}", inactiveId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":1}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("product_not_available"));
        assertEquals(0, cartCalls[0]);

        PRODUCT.handle(request -> Response.ok("""
                {"items":[]}
                """));
        mockMvc.perform(post("/api/cart/merge")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"productId":"%s","quantity":1}]}
                                """.formatted(missingId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(0, cartCalls[0]);

        PRODUCT.handle(request -> Response.ok("""
                {"items":[%s]}
                """.formatted(productJson(inactiveId, "USD", false, 10))));
        mockMvc.perform(post("/api/cart/merge")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[{"productId":"%s","quantity":1}]}
                                """.formatted(inactiveId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("product_not_available"));
        assertEquals(0, cartCalls[0]);

        PRODUCT.handle(request -> Response.ok("""
                {"items":[%s,%s]}
                """.formatted(
                productJson(usdId, "USD", true, 10),
                productJson(eurId, "EUR", true, 10)
        )));
        mockMvc.perform(post("/api/cart/merge")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"items":[
                                  {"productId":"%s","quantity":1},
                                  {"productId":"%s","quantity":1}
                                ]}
                                """.formatted(usdId, eurId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_currency_conflict"));
        assertEquals(0, cartCalls[0]);

        PRODUCT.handle(request -> {
            if (request.method().equals("GET")
                    && request.path().equals("/api/products/" + usdId)) {
                return Response.ok(productJson(usdId, "USD", true, 10));
            }
            return new Response(404, problem("product_not_found", "Product not found"));
        });
        mockMvc.perform(post("/api/cart/items")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId":"%s","quantity":1}
                                """.formatted(usdId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_quantity_exceeded"));
        assertEquals(1, cartCalls[0]);

        CART.handle(request -> {
            cartCalls[0]++;
            return new Response(409, problem("cart_currency_conflict", "Currency mismatch"));
        });
        mockMvc.perform(put("/api/cart/items/{productId}", usdId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantity":1}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("cart_currency_conflict"));
        assertEquals(2, cartCalls[0]);

        CART.handle(request -> {
            assertEquals("GET", request.method());
            return Response.ok(cartSnapshotJson(customerId, null, "", 0, null));
        });
        mockMvc.perform(get("/api/cart").header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.totalQuantity").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0.0))
                .andExpect(jsonPath("$.currency").value(nullValue()))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()))
                .andExpect(jsonPath("$.customerId").doesNotExist());

        int productRequests = PRODUCT.requests().size();
        int cartRequests = CART.requests().size();
        String tooManyItems = java.util.stream.IntStream.range(0, 101)
                .mapToObj(index -> "{\"productId\":\"%s\",\"quantity\":1}"
                        .formatted(UUID.randomUUID()))
                .collect(java.util.stream.Collectors.joining(","));
        mockMvc.perform(post("/api/cart/merge")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[" + tooManyItems + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(productRequests, PRODUCT.requests().size());
        assertEquals(cartRequests, CART.requests().size());
    }

    @Test
    void scopesNotificationsToCustomerAndMarksRead() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();
        String notification = notificationJson(notificationId, orderId, customerId, "ACCEPTED", null);
        String readNotification = notificationJson(
                notificationId,
                orderId,
                customerId,
                "ACCEPTED",
                "2026-01-02T00:00:00Z"
        );
        NOTIFICATION.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/notifications")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                assertEquals(orderId.toString(), request.query().get("orderId"));
                assertEquals("ORDER_CREATED", request.query().get("type"));
                assertEquals("ACCEPTED", request.query().get("status"));
                assertEquals("true", request.query().get("unread"));
                assertEquals("0", request.query().get("page"));
                assertEquals("10", request.query().get("size"));
                return Response.ok(notificationPageJson(notification));
            }
            if (route.equals("GET /api/notifications/" + notificationId)) {
                return Response.ok(notification);
            }
            if (route.equals("POST /api/notifications/" + notificationId + "/read")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return Response.ok(readNotification);
            }
            if (route.equals("POST /api/notifications/read-all")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                return Response.ok("{\"updated\":2}");
            }
            return new Response(404, """
                    {"type":"about:blank","title":"Not Found","status":404,"detail":"Notification not found"}
                    """);
        });

        String session = customerToken(customerId);
        mockMvc.perform(get("/api/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + session)
                        .param("orderId", orderId.toString())
                        .param("type", "ORDER_CREATED")
                        .param("status", "ACCEPTED")
                        .param("unread", "true")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(notificationId.toString()));

        mockMvc.perform(get("/api/notifications/{id}", notificationId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(notificationId.toString()))
                .andExpect(jsonPath("$.customerId").doesNotExist())
                .andExpect(jsonPath("$.paymentId").doesNotExist())
                .andExpect(jsonPath("$.channel").doesNotExist())
                .andExpect(jsonPath("$.recipient").doesNotExist())
                .andExpect(jsonPath("$.acceptedAt").doesNotExist())
                .andExpect(jsonPath("$.sentAt").doesNotExist())
                .andExpect(jsonPath("$.lastError").doesNotExist())
                .andExpect(jsonPath("$.attemptCount").doesNotExist());

        mockMvc.perform(post("/api/notifications/{id}/read", notificationId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.readAt").value("2026-01-02T00:00:00Z"))
                .andExpect(jsonPath("$.customerId").doesNotExist());

        mockMvc.perform(post("/api/notifications/read-all").header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(2));

        NOTIFICATION.handle(request -> Response.ok(notificationJson(
                notificationId,
                orderId,
                UUID.randomUUID(),
                "ACCEPTED",
                null
        )));
        mockMvc.perform(get("/api/notifications/{id}", notificationId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("notification_not_found"));

        NOTIFICATION.handle(request -> new Response(404, """
                {"type":"about:blank","title":"Not Found","status":404,"detail":"Notification not found"}
                """));
        mockMvc.perform(get("/api/notifications/{id}", notificationId).header(HttpHeaders.AUTHORIZATION, "Bearer " + session))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("notification_not_found"));

        int notificationRequests = NOTIFICATION.requests().size();
        mockMvc.perform(get("/api/notifications").header(HttpHeaders.AUTHORIZATION, "Bearer " + session).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(notificationRequests, NOTIFICATION.requests().size());
    }

    @Test
    void protectsAdminEndpointsAndForwardsAdminOperations() throws Exception {
        mockMvc.perform(get("/api/admin/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(PRODUCT.requests().isEmpty());

        mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"wrong"}
                                """))
                .andExpect(status().isUnauthorized());
        MvcResult login = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"local-admin-token"}
                                """))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_admin_session=")))
                .andReturn();
        String adminSessionValue = cookieValue(login, SessionService.ADMIN_COOKIE);
        Cookie adminCookie = new Cookie(SessionService.ADMIN_COOKIE, adminSessionValue);

        mockMvc.perform(get("/api/admin/auth/session").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        UUID productId = UUID.randomUUID();
        PRODUCT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/products")) {
                assertEquals("coffee", request.query().get("q"));
                assertFalse(request.query().containsKey("sellerId"));
                return Response.ok("""
                        {"items":[%s],"page":0,"size":20,"totalElements":1,"totalPages":1}
                        """.formatted(productJson(productId)));
            }
            if (route.equals("GET /api/products/" + productId)) {
                return Response.ok(productJson(productId));
            }
            if (route.equals("POST /api/products")) {
                assertTrue(request.body().contains("Admin Created"));
                return Response.created(productJson(productId));
            }
            if (route.equals("PUT /api/products/" + productId)) {
                assertTrue(request.body().contains("Admin Updated"));
                return Response.ok(productJson(productId));
            }
            if (route.equals("DELETE /api/products/" + productId)) {
                return new Response(204, "");
            }
            if (route.equals("GET /api/products/" + productId + "/stock")) {
                return Response.ok(productStockJson(productId));
            }
            if (route.equals("PUT /api/products/" + productId + "/stock")) {
                assertTrue(request.body().contains("\"onHand\":15"));
                assertTrue(request.body().contains("\"stockVersion\":1"));
                return Response.ok(productStockJson(productId));
            }
            if (route.equals("POST /api/products/" + productId + "/stock/adjustments")) {
                assertEquals("stock-key", request.header("idempotency-key"));
                assertTrue(request.body().contains("RESTOCK"));
                return Response.ok(productStockJson(productId));
            }
            return new Response(404, problem("product_not_found", "Product not found"));
        });
        mockMvc.perform(get("/api/admin/products")
                        .cookie(adminCookie)
                        .param("q", "coffee"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(productId.toString()))
                .andExpect(jsonPath("$.items[0].version").value(0));

        mockMvc.perform(get("/api/admin/products/{id}", productId).cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(productId.toString()))
                .andExpect(jsonPath("$.stockVersion").value(0));
        mockMvc.perform(post("/api/admin/products")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"ADMIN","sellerId":"%s","name":"Admin Created","unitPrice":21.25}
                                """.formatted(SELLER_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(productId.toString()));
        mockMvc.perform(put("/api/admin/products/{id}", productId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Admin Updated","version":0}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Coffee"));
        mockMvc.perform(get("/api/admin/products/{id}/stock", productId).cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(15));
        mockMvc.perform(put("/api/admin/products/{id}/stock", productId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":15,"stockVersion":1}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockVersion").value(1));

        long adjustmentsBefore = PRODUCT.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().endsWith("/stock/adjustments"))
                .count();
        mockMvc.perform(post("/api/admin/products/{id}/stock/adjustments", productId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":5,"type":"RESTOCK","reason":"restock"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(adjustmentsBefore, PRODUCT.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().endsWith("/stock/adjustments"))
                .count());
        mockMvc.perform(post("/api/admin/products/{id}/stock/adjustments", productId)
                        .cookie(adminCookie)
                        .header("Idempotency-Key", "stock-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":5,"type":"RESTOCK","reason":"restock"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(15));
        mockMvc.perform(delete("/api/admin/products/{id}", productId).cookie(adminCookie))
                .andExpect(status().isNoContent());

        UUID manualPaymentId = UUID.randomUUID();
        PAYMENT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/admin/payments/manual-reconciliation")) {
                assertEquals("Bearer local-dev-token", request.header("authorization"));
                assertEquals("5", request.query().get("limit"));
                return Response.ok("[" + manualQueueItemJson(manualPaymentId) + "]");
            }
            if (route.equals("POST /api/admin/payments/" + manualPaymentId + "/manual-reconciliation")) {
                assertEquals("Bearer local-dev-token", request.header("authorization"));
                assertTrue(request.body().contains("LOOKUP_ONLY"));
                assertTrue(request.body().contains("ops"));
                return Response.ok(manualResultJson(manualPaymentId));
            }
            return new Response(404, "{\"error\":\"not_found\",\"message\":\"Not found\"}");
        });

        mockMvc.perform(get("/api/admin/payments/manual-reconciliation")
                        .cookie(adminCookie)
                        .param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].paymentId").value(manualPaymentId.toString()));

        mockMvc.perform(post("/api/admin/payments/{paymentId}/manual-reconciliation", manualPaymentId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mode":"LOOKUP_ONLY","operator":"ops","note":"check"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("LOOKED_UP"));

        UUID adminOrderId = UUID.randomUUID();
        UUID adminOrderCustomerId = UUID.randomUUID();
        UUID adminOrderPaymentId = UUID.randomUUID();
        UUID adminOrderNotificationId = UUID.randomUUID();
        ORDER.handle(request -> Response.ok(orderJson(
                adminOrderId,
                adminOrderCustomerId,
                UUID.randomUUID(),
                "CONFIRMED"
        )));
        PAYMENT.handle(request -> {
            if (request.path().equals("/api/payments/by-order/" + adminOrderId)) {
                return Response.ok(paymentJson(
                        adminOrderPaymentId,
                        adminOrderId,
                        adminOrderCustomerId,
                        "SUCCEEDED"
                ));
            }
            return new Response(404, "{\"error\":\"not_found\",\"message\":\"Not found\"}");
        });
        NOTIFICATION.handle(request -> Response.ok(notificationPageJson(notificationJson(
                adminOrderNotificationId,
                adminOrderId,
                adminOrderCustomerId,
                "ACCEPTED",
                null
        ))));
        mockMvc.perform(get("/api/admin/orders/{orderId}", adminOrderId).cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.id").value(adminOrderId.toString()))
                .andExpect(jsonPath("$.payment.gatewayReference").value("gw_test"))
                .andExpect(jsonPath("$.payment.lastError").value("internal gateway detail"))
                .andExpect(jsonPath("$.notifications[0].customerId").value(adminOrderCustomerId.toString()))
                .andExpect(jsonPath("$.notifications[0].lastError").value("internal delivery warning"));

        mockMvc.perform(post("/api/admin/auth/logout"))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
    }

    @Test
    void forwardsAdminPaymentConflictQueueAndResolution() throws Exception {
        mockMvc.perform(get("/api/admin/payment-conflicts"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(ORDER.requests().isEmpty());

        Cookie adminCookie = adminCookie();
        UUID conflictId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        String unresolved = """
                {
                  "id":"%s",
                  "eventId":"%s",
                  "orderId":"%s",
                  "paymentId":"%s",
                  "reason":"SUCCEEDED_AFTER_CANCELLED",
                  "currentOrderStatus":"CANCELLED",
                  "incomingStatus":"SUCCEEDED",
                  "eventType":"PaymentSucceeded",
                  "amount":42.50,
                  "currency":"USD",
                  "detectedAt":"2026-12-22T12:00:00Z",
                  "resolvedAt":null,
                  "resolution":null,
                  "resolvedBy":null,
                  "notes":null
                }
                """.formatted(conflictId, eventId, orderId, paymentId);
        String resolved = """
                {
                  "id":"%s",
                  "eventId":"%s",
                  "orderId":"%s",
                  "paymentId":"%s",
                  "reason":"SUCCEEDED_AFTER_CANCELLED",
                  "currentOrderStatus":"CANCELLED",
                  "incomingStatus":"SUCCEEDED",
                  "eventType":"PaymentSucceeded",
                  "amount":42.50,
                  "currency":"USD",
                  "detectedAt":"2026-12-22T12:00:00Z",
                  "resolvedAt":"2026-12-22T12:05:00Z",
                  "resolution":"REFUND_CONFIRMED",
                  "resolvedBy":"ops-admin",
                  "notes":"Refund completed in PSP"
                }
                """.formatted(conflictId, eventId, orderId, paymentId);
        UUID alreadyResolvedId = UUID.randomUUID();
        ORDER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/admin/payment-conflicts")) {
                assertEquals("false", request.query().get("resolved"));
                String size = request.query().get("size");
                if ("10".equals(size)) {
                    assertEquals("SUCCEEDED_AFTER_CANCELLED", request.query().get("reason"));
                    assertEquals("0", request.query().get("page"));
                } else {
                    assertEquals("20", size);
                }
                return Response.ok("""
                        {"items":[%s],"page":0,"size":%s,"totalElements":1,"totalPages":1}
                        """.formatted(unresolved, size));
            }
            if (route.equals("POST /api/admin/payment-conflicts/" + conflictId + "/resolve")) {
                assertTrue(request.body().contains("\"resolution\":\"REFUND_CONFIRMED\""));
                assertTrue(request.body().contains("\"operator\":\"ops-admin\""));
                assertTrue(request.body().contains("\"note\":\"Refund completed in PSP\""));
                return Response.ok(resolved);
            }
            if (route.equals("POST /api/admin/payment-conflicts/" + alreadyResolvedId + "/resolve")) {
                return new Response(409, """
                        {"type":"about:blank","title":"Conflict","status":409,
                         "detail":"Payment conflict is already resolved","code":"payment_conflict_resolved"}
                        """);
            }
            return new Response(404, problem("payment_conflict_not_found", "Conflict not found"));
        });

        mockMvc.perform(get("/api/admin/payment-conflicts")
                        .cookie(adminCookie)
                        .param("resolved", "false")
                        .param("reason", "SUCCEEDED_AFTER_CANCELLED")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(conflictId.toString()))
                .andExpect(jsonPath("$.items[0].reason").value("SUCCEEDED_AFTER_CANCELLED"))
                .andExpect(jsonPath("$.items[0].resolvedAt").doesNotExist())
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(post("/api/admin/payment-conflicts/{conflictId}/resolve", conflictId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution":"REFUND_CONFIRMED",
                                  "operator":"ops-admin",
                                  "note":"Refund completed in PSP"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolution").value("REFUND_CONFIRMED"))
                .andExpect(jsonPath("$.resolvedBy").value("ops-admin"));

        int orderRequestCount = ORDER.requests().size();
        mockMvc.perform(post("/api/admin/payment-conflicts/{conflictId}/resolve", conflictId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution":"ACKNOWLEDGED",
                                  "operator":"ops-admin",
                                  "note":" "
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(orderRequestCount, ORDER.requests().size());

        mockMvc.perform(post("/api/admin/payment-conflicts/{conflictId}/resolve", alreadyResolvedId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "resolution":"ACKNOWLEDGED",
                                  "operator":"ops-admin",
                                  "note":"Second attempt"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("payment_conflict_resolved"));

        mockMvc.perform(get("/api/admin/payment-conflicts").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(conflictId.toString()));
        StubHttpServer.Request defaultListRequest = ORDER.requests().stream()
                .filter(request -> request.method().equals("GET")
                        && request.path().equals("/api/admin/payment-conflicts"))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertEquals("false", defaultListRequest.query().get("resolved"));
        assertFalse(defaultListRequest.query().containsKey("reason"));
    }

    @Test
    void forwardsAdminCustomersNotificationsPaymentsAndOrders() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();
        String customer = customerJson(customerId, "admin-customer@example.com", "Admin Customer");
        CUSTOMER.handle(request -> {
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            String route = request.method() + " " + request.path();
            if (route.equals("GET /v1/customers")) {
                assertEquals("1", request.query().get("page"));
                assertEquals("5", request.query().get("size"));
                return Response.ok("""
                        {"items":[%s],"page":1,"size":5,"totalElements":1,"totalPages":1}
                        """.formatted(customer));
            }
            if (route.equals("POST /v1/customers")) {
                assertTrue(request.body().contains("created@example.com"));
                assertTrue(request.body().contains("\"password\":\"admin-created-secret\""));
                return Response.created(customerJson(customerId, "created@example.com", "Created"));
            }
            if (route.equals("PUT /v1/customers/" + customerId)) {
                assertTrue(request.body().contains("updated@example.com"));
                return Response.ok(customerJson(customerId, "updated@example.com", "Updated"));
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        });
        String notification = notificationJson(notificationId, orderId, customerId, "ACCEPTED", null);
        NOTIFICATION.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/notifications")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                assertEquals(orderId.toString(), request.query().get("orderId"));
                assertEquals("ORDER_CREATED", request.query().get("type"));
                assertEquals("ACCEPTED", request.query().get("status"));
                assertEquals("true", request.query().get("unread"));
                assertEquals("1", request.query().get("page"));
                assertEquals("5", request.query().get("size"));
                return Response.ok(notificationPageJson(notification));
            }
            if (route.equals("GET /api/notifications/" + notificationId)) {
                return Response.ok(notification);
            }
            return new Response(404, """
                    {"type":"about:blank","title":"Not Found","status":404,"detail":"Notification not found"}
                    """);
        });
        String payment = paymentJson(paymentId, orderId, customerId, "SUCCEEDED");
        PAYMENT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/payments")) {
                assertEquals(customerId.toString(), request.query().get("customerId"));
                assertEquals("SUCCEEDED", request.query().get("status"));
                assertEquals("2", request.query().get("page"));
                assertEquals("10", request.query().get("size"));
                return Response.ok("""
                        {"items":[%s],"page":2,"size":10,"totalElements":1,"totalPages":1}
                        """.formatted(payment));
            }
            return new Response(404, "{\"error\":\"not_found\",\"message\":\"Not found\"}");
        });
        ORDER.handle(request -> {
            assertEquals("GET", request.method());
            assertEquals("/api/orders", request.path());
            assertEquals(customerId.toString(), request.query().get("customerId"));
            assertEquals("CONFIRMED", request.query().get("status"));
            assertEquals("1", request.query().get("page"));
            assertEquals("5", request.query().get("size"));
            return Response.ok(orderPageJson(orderId, customerId, UUID.randomUUID()));
        });
        Cookie adminCookie = adminCookie();

        mockMvc.perform(get("/api/admin/customers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(CUSTOMER.requests().isEmpty());

        mockMvc.perform(get("/api/admin/customers")
                        .cookie(adminCookie)
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5));

        mockMvc.perform(post("/api/admin/customers")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"created@example.com","name":"Created","password":"admin-created-secret"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("created@example.com"));

        mockMvc.perform(put("/api/admin/customers/{customerId}", customerId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"updated@example.com","name":"Updated"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated"));

        mockMvc.perform(get("/api/admin/notifications")
                        .cookie(adminCookie)
                        .param("customerId", customerId.toString())
                        .param("orderId", orderId.toString())
                        .param("type", "ORDER_CREATED")
                        .param("status", "ACCEPTED")
                        .param("unread", "true")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(notificationId.toString()))
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.items[0].recipient").value("customer@example.com"))
                .andExpect(jsonPath("$.items[0].channel").value("EMAIL"))
                .andExpect(jsonPath("$.items[0].lastError").value("internal delivery warning"));

        mockMvc.perform(get("/api/admin/notifications/{id}", notificationId).cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.attemptCount").value(1))
                .andExpect(jsonPath("$.lastError").value("internal delivery warning"));

        mockMvc.perform(get("/api/admin/payments")
                        .cookie(adminCookie)
                        .param("customerId", customerId.toString())
                        .param("status", "SUCCEEDED")
                        .param("page", "2")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.items[0].customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.items[0].gatewayReference").value("gw_test"))
                .andExpect(jsonPath("$.items[0].lastError").value("internal gateway detail"));

        mockMvc.perform(get("/api/admin/orders")
                        .cookie(adminCookie)
                        .param("customerId", customerId.toString())
                        .param("status", "CONFIRMED")
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(orderId.toString()));
    }

    @Test
    void protectsAndForwardsAdminSellerOperations() throws Exception {
        mockMvc.perform(get("/api/admin/sellers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(SELLER.requests().isEmpty());

        MvcResult login = mockMvc.perform(post("/api/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"token":"local-admin-token"}
                                """))
                .andExpect(status().isNoContent())
                .andReturn();
        Cookie adminCookie = new Cookie(
                SessionService.ADMIN_COOKIE,
                cookieValue(login, SessionService.ADMIN_COOKIE)
        );

        UUID sellerId = UUID.randomUUID();
        SELLER.handle(request -> {
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            String route = request.method() + " " + request.path();
            if (route.equals("GET /v1/sellers")) {
                assertEquals("1", request.query().get("page"));
                assertEquals("5", request.query().get("size"));
                return Response.ok("""
                        {"items":[%s],"page":1,"size":5,"totalElements":1,"totalPages":1}
                        """.formatted(sellerJson(sellerId, "Demo Shop", "seller@example.com")));
            }
            if (route.equals("GET /v1/sellers/" + sellerId)) {
                return Response.ok(sellerJson(sellerId, "Demo Shop", "seller@example.com"));
            }
            if (route.equals("POST /v1/sellers")) {
                assertTrue(request.body().contains("New Shop"));
                assertTrue(request.body().contains("new@example.com"));
                assertTrue(request.body().contains("\"password\":\"seller-admin-secret\""));
                return Response.created(sellerJson(sellerId, "New Shop", "new@example.com"));
            }
            if (route.equals("PUT /v1/sellers/" + sellerId)) {
                assertTrue(request.body().contains("Updated Shop"));
                assertTrue(request.body().contains("updated@example.com"));
                return Response.ok(sellerJson(sellerId, "Updated Shop", "updated@example.com"));
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        });

        mockMvc.perform(get("/api/admin/sellers")
                        .cookie(adminCookie)
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sellerId").value(sellerId.toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5));

        mockMvc.perform(get("/api/admin/sellers/{sellerId}", sellerId)
                        .cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Demo Shop"))
                .andExpect(jsonPath("$.email").value("seller@example.com"));

        mockMvc.perform(post("/api/admin/sellers")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"New Shop","email":"new@example.com","password":"seller-admin-secret"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("New Shop"))
                .andExpect(jsonPath("$.email").value("new@example.com"));

        mockMvc.perform(put("/api/admin/sellers/{sellerId}", sellerId)
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Shop","email":"updated@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Shop"))
                .andExpect(jsonPath("$.email").value("updated@example.com"));

        mockMvc.perform(get("/api/admin/sellers").param("size", "101").cookie(adminCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        int requestsBeforeRejectedCreate = SELLER.requests().size();
        mockMvc.perform(post("/api/admin/sellers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"No Cookie","email":"nocookie@example.com"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(requestsBeforeRejectedCreate, SELLER.requests().size());
    }

    @Test
    void updatesCustomerProfileWithJwt() throws Exception {
        UUID customerId = UUID.randomUUID();
        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            String route = request.method() + " " + request.path();
            if (route.equals("GET /v1/customers/" + customerId)) {
                return Response.ok(customerJson(customerId, "alice@example.com", "Alice"));
            }
            if (route.equals("PUT /v1/customers/" + customerId)) {
                assertTrue(request.body().contains("\"email\":\"new@example.com\""));
                assertTrue(request.body().contains("\"name\":\"New Name\""));
                return Response.ok(customerJson(customerId, "new@example.com", "New Name"));
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));
        String token = customerToken(customerId);

        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.name").value("Alice"));

        mockMvc.perform(put("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"new@example.com","name":"New Name"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.email").value("new@example.com"))
                .andExpect(jsonPath("$.name").value("New Name"));

        mockMvc.perform(put("/api/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"new@example.com","name":"New Name"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(put("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"","name":"New Name"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        CUSTOMER.handle(withActiveAuthState("customers", request -> new Response(
                409,
                problem("duplicate_email", "Email already exists")
        )));
        mockMvc.perform(put("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"taken@example.com","name":"New Name"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_email"));
    }

    @Test
    void logsInSellerAndIsolatesSellerTokenFromBuyerAndAdmin() throws Exception {
        UUID sellerId = UUID.randomUUID();
        String seller = sellerJson(sellerId, "Demo Seller", "seller@example.com");
        String sellerAuth = sellerAuthJson(sellerId, "Demo Seller", "seller@example.com", 2L);
        SELLER.handle(withActiveAuthState("sellers", request -> {
            assertEquals("Bearer local-dev-token", request.header("authorization"));
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/sellers/authenticate")) {
                JsonNode body = JSON.readTree(request.body());
                assertEquals("seller@example.com", body.get("email").asString());
                assertEquals("seller-secret", body.get("password").asString());
                return Response.ok(sellerAuth);
            }
            if (route.equals("POST /v1/sellers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/sellers/auth-sessions/revoke")) {
                return new Response(204, "");
            }
            if (route.equals("GET /v1/sellers/" + sellerId)) {
                return Response.ok(seller);
            }
            if (route.equals("PUT /v1/sellers/" + sellerId)) {
                assertTrue(request.body().contains("\"name\":\"Updated Seller\""));
                assertTrue(request.body().contains("\"email\":\"updated@example.com\""));
                return Response.ok(sellerJson(sellerId, "Updated Seller", "updated@example.com"));
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        }));

        MvcResult login = mockMvc.perform(post("/api/seller/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"seller@example.com","password":"seller-secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_seller_refresh_token=")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("HttpOnly")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("SameSite=Lax")))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Path=/api/seller/auth")))
                .andExpect(header().string(
                        HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.not(containsString("bff_seller_session"))
                ))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtTokenService.accessTtl().toSeconds()))
                .andExpect(jsonPath("$.seller.sellerId").value(sellerId.toString()))
                .andExpect(jsonPath("$.seller.email").value("seller@example.com"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.seller.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.seller.authVersion").doesNotExist())
                .andReturn();
        assertRefreshCookie(
                login,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        String sellerAccessToken = JSON.readTree(login.getResponse().getContentAsString())
                .get("accessToken")
                .asString();
        String sellerRefresh = cookieValue(login, AuthCookieService.SELLER_REFRESH_COOKIE);
        StubHttpServer.Request authSessionRequest = SELLER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/sellers/auth-sessions"))
                .findFirst()
                .orElseThrow();
        JsonNode authSessionBody = JSON.readTree(authSessionRequest.body());
        UUID sessionId = UUID.fromString(authSessionBody.get("sessionId").asString());
        UUID refreshTokenId = UUID.fromString(authSessionBody.get("tokenId").asString());
        assertEquals(sellerId.toString(), authSessionBody.get("sellerId").asString());
        assertEquals(2L, authSessionBody.get("authVersion").asLong());
        Jwt sellerJwt = jwtTokenService.accessTokenDecoder().decode(sellerAccessToken);
        assertEquals(JwtTokenService.ISSUER, sellerJwt.getClaimAsString("iss"));
        assertEquals(sellerId.toString(), sellerJwt.getSubject());
        assertEquals("seller", sellerJwt.getClaimAsString("role"));
        assertEquals("access", sellerJwt.getClaimAsString("typ"));
        assertEquals(sessionId.toString(), sellerJwt.getClaimAsString("sid"));
        assertEquals(2L, ((Number) sellerJwt.getClaim("ver")).longValue());
        JwtTokenService.RefreshClaims refreshClaims = jwtTokenService.parseRefreshToken(sellerRefresh);
        assertEquals(sellerId, refreshClaims.subjectId());
        assertEquals("seller", refreshClaims.role());
        assertEquals(sessionId, refreshClaims.sessionId());
        assertEquals(refreshTokenId, refreshClaims.tokenId());
        assertEquals(2L, refreshClaims.authVersion());
        assertTrue(SELLER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/sellers/by-email")));

        String buyerToken = customerToken(UUID.randomUUID());
        mockMvc.perform(get("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId.toString()));
        mockMvc.perform(put("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Seller","email":"updated@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Seller"))
                .andExpect(jsonPath("$.email").value("updated@example.com"));

        mockMvc.perform(get("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        int productRequestsBefore = PRODUCT.requests().size();
        mockMvc.perform(get("/api/admin/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(productRequestsBefore, PRODUCT.requests().size());

        int revokesBefore = countRequests(SELLER, "POST", "/v1/sellers/auth-sessions/revoke");
        MvcResult loggedOut = mockMvc.perform(post("/api/seller/auth/logout")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, sellerRefresh)))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(
                loggedOut,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        StubHttpServer.Request revokeRequest = SELLER.lastRequest();
        assertEquals("POST", revokeRequest.method());
        assertEquals("/v1/sellers/auth-sessions/revoke", revokeRequest.path());
        JsonNode revokeBody = JSON.readTree(revokeRequest.body());
        assertEquals(sellerId.toString(), revokeBody.get("sellerId").asString());
        assertEquals(sessionId.toString(), revokeBody.get("sessionId").asString());
        assertEquals(revokesBefore + 1, countRequests(SELLER, "POST", "/v1/sellers/auth-sessions/revoke"));

        MvcResult logoutWithoutCookie = mockMvc.perform(post("/api/seller/auth/logout"))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(
                logoutWithoutCookie,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        MvcResult logoutInvalidCookie = mockMvc.perform(post("/api/seller/auth/logout")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, "bad-token")))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(
                logoutInvalidCookie,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        assertEquals(revokesBefore + 1, countRequests(SELLER, "POST", "/v1/sellers/auth-sessions/revoke"));

        SELLER.handle(withActiveAuthState("sellers", request -> new Response(
                409,
                problem("duplicate_email", "Email already exists")
        )));
        mockMvc.perform(put("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Other Seller","email":"taken@example.com"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("duplicate_email"));

        SELLER.handle(request -> new Response(
                401,
                problem("invalid_credentials", "Invalid email or password")
        ));
        mockMvc.perform(post("/api/seller/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"ghost@example.com","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void scopesSellerCatalogOperationsToSessionSeller() throws Exception {
        UUID ownProductId = UUID.randomUUID();
        UUID foreignProductId = UUID.randomUUID();
        UUID foreignSellerId = UUID.randomUUID();
        String foreignProduct = productJson(foreignProductId)
                .replace(SELLER_ID.toString(), foreignSellerId.toString());
        PRODUCT.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/products")) {
                assertEquals(SELLER_ID.toString(), request.query().get("sellerId"));
                assertEquals("0", request.query().get("page"));
                assertEquals("20", request.query().get("size"));
                return Response.ok("""
                        {"items":[%s],"page":0,"size":20,"totalElements":1,"totalPages":1}
                        """.formatted(productJson(ownProductId)));
            }
            if (route.equals("GET /api/products/" + ownProductId)) {
                return Response.ok(productJson(ownProductId));
            }
            if (route.equals("GET /api/products/" + foreignProductId)) {
                return Response.ok(foreignProduct);
            }
            if (route.equals("POST /api/products")) {
                assertTrue(request.body().contains("\"sellerId\":\"" + SELLER_ID + "\""));
                assertFalse(request.body().contains("evil-seller"));
                return Response.created(productJson(ownProductId));
            }
            if (route.equals("PUT /api/products/" + ownProductId)) {
                assertTrue(request.body().contains("Updated Coffee"));
                return Response.ok(productJson(ownProductId));
            }
            if (route.equals("DELETE /api/products/" + ownProductId)) {
                return new Response(204, "");
            }
            if (route.equals("GET /api/products/" + ownProductId + "/stock")) {
                return Response.ok(productStockJson(ownProductId));
            }
            if (route.equals("PUT /api/products/" + ownProductId + "/stock")) {
                assertTrue(request.body().contains("\"stockVersion\":0"));
                return Response.ok(productStockJson(ownProductId));
            }
            if (route.equals("POST /api/products/" + ownProductId + "/stock/adjustments")) {
                assertEquals("stock-key", request.header("idempotency-key"));
                assertTrue(request.body().contains("RESTOCK"));
                return Response.ok(productStockJson(ownProductId));
            }
            return new Response(404, problem("product_not_found", "Product not found"));
        });
        String sellerCookie = sellerToken(SELLER_ID);

        mockMvc.perform(get("/api/seller/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .param("sellerId", foreignSellerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(ownProductId.toString()))
                .andExpect(jsonPath("$.items[0].sellerId").value(SELLER_ID.toString()))
                .andExpect(jsonPath("$.items[0].version").value(0))
                .andExpect(jsonPath("$.items[0].stockVersion").value(0))
                .andExpect(jsonPath("$.items[0].availableQuantity").value(100));

        mockMvc.perform(post("/api/seller/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"sku":"NEW","sellerId":"evil-seller","name":"New","unitPrice":5.00}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(ownProductId.toString()));

        mockMvc.perform(get("/api/seller/products/{id}", ownProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(SELLER_ID.toString()));
        mockMvc.perform(put("/api/seller/products/{id}", ownProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Updated Coffee","version":0}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/seller/products/{id}/stock", ownProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onHand").value(15));
        mockMvc.perform(put("/api/seller/products/{id}/stock", ownProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":15,"stockVersion":0}
                                """))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/seller/products/{id}/stock/adjustments", ownProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .header("Idempotency-Key", "stock-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":5,"type":"RESTOCK","reason":"restock"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockVersion").value(1));
        long adjustmentsBefore = PRODUCT.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().endsWith("/stock/adjustments"))
                .count();
        mockMvc.perform(post("/api/seller/products/{id}/stock/adjustments", ownProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":5,"type":"RESTOCK","reason":"restock"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));
        assertEquals(adjustmentsBefore, PRODUCT.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().endsWith("/stock/adjustments"))
                .count());
        mockMvc.perform(delete("/api/seller/products/{id}", ownProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isNoContent());

        int beforeForeignGet = PRODUCT.requests().size();
        mockMvc.perform(get("/api/seller/products/{id}", foreignProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignGet + 1, PRODUCT.requests().size());

        int beforeForeignPut = PRODUCT.requests().size();
        mockMvc.perform(put("/api/seller/products/{id}", foreignProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Hijack","version":0}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignPut + 1, PRODUCT.requests().size());

        int beforeForeignStock = PRODUCT.requests().size();
        mockMvc.perform(post("/api/seller/products/{id}/stock/adjustments", foreignProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .header("Idempotency-Key", "foreign-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"delta":5,"type":"RESTOCK","reason":"restock"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignStock + 1, PRODUCT.requests().size());

        int beforeForeignDelete = PRODUCT.requests().size();
        mockMvc.perform(delete("/api/seller/products/{id}", foreignProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignDelete + 1, PRODUCT.requests().size());

        int beforeForeignStockGet = PRODUCT.requests().size();
        mockMvc.perform(get("/api/seller/products/{id}/stock", foreignProductId).header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignStockGet + 1, PRODUCT.requests().size());

        int beforeForeignStockPut = PRODUCT.requests().size();
        mockMvc.perform(put("/api/seller/products/{id}/stock", foreignProductId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"onHand":0,"stockVersion":0}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("product_not_found"));
        assertEquals(beforeForeignStockPut + 1, PRODUCT.requests().size());

        int beforeUnauthorized = PRODUCT.requests().size();
        mockMvc.perform(get("/api/seller/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(beforeUnauthorized, PRODUCT.requests().size());
    }

    @Test
    void forwardsSellerOrdersAndRevenueWithSessionSellerId() throws Exception {
        UUID sellerId = UUID.randomUUID();
        UUID otherSellerId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        ORDER.handle(request -> {
            assertEquals(sellerId.toString(), request.query().get("sellerId"));
            String route = request.method() + " " + request.path();
            if (route.equals("GET /api/seller/orders")) {
                assertEquals("CONFIRMED", request.query().get("status"));
                assertEquals("1", request.query().get("page"));
                assertEquals("5", request.query().get("size"));
                return Response.ok("""
                        {
                          "items":[{
                            "orderId":"%s",
                            "status":"CONFIRMED",
                            "currency":"USD",
                            "createdAt":"2026-01-01T00:00:00Z",
                            "cancellationReason":null,
                            "itemCount":1,
                            "totalQuantity":2,
                            "sellerTotalAmount":42.50
                          }],
                          "page":1,
                          "size":5,
                          "totalElements":1,
                          "totalPages":1
                        }
                        """.formatted(orderId));
            }
            if (route.equals("GET /api/seller/orders/" + orderId)) {
                return Response.ok("""
                        {
                          "orderId":"%s",
                          "status":"CONFIRMED",
                          "currency":"USD",
                          "createdAt":"2026-01-01T00:00:00Z",
                          "cancellationReason":null,
                          "itemCount":1,
                          "totalQuantity":2,
                          "sellerTotalAmount":42.50,
                          "items":[{
                            "lineNumber":1,
                            "productId":"%s",
                            "productName":"Coffee",
                            "quantity":2,
                            "unitPrice":21.25,
                            "lineTotal":42.50
                          }]
                        }
                        """.formatted(orderId, UUID.randomUUID()));
            }
            if (route.equals("GET /api/seller/revenue")) {
                return Response.ok("""
                        {
                          "items":[{
                            "currency":"USD",
                            "confirmedRevenue":42.50,
                            "confirmedOrders":1,
                            "pendingAmount":21.25,
                            "pendingOrders":1,
                            "cancelledOrders":1
                          }]
                        }
                        """);
            }
            return new Response(404, problem("order_not_found", "Order not found"));
        });
        String sellerCookie = sellerToken(sellerId);

        mockMvc.perform(get("/api/seller/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .param("status", "CONFIRMED")
                        .param("page", "1")
                        .param("size", "5")
                        .param("sellerId", otherSellerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].sellerTotalAmount").value(42.50));

        mockMvc.perform(get("/api/seller/orders/{orderId}", orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .param("sellerId", otherSellerId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(orderId.toString()))
                .andExpect(jsonPath("$.items[0].productName").value("Coffee"));

        mockMvc.perform(get("/api/seller/revenue").header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].confirmedRevenue").value(42.50))
                .andExpect(jsonPath("$.items[0].pendingAmount").value(21.25));

        mockMvc.perform(get("/api/seller/orders/{orderId}", UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("order_not_found"));

        int beforeUnauthorized = ORDER.requests().size();
        mockMvc.perform(get("/api/seller/revenue"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(beforeUnauthorized, ORDER.requests().size());

        int beforeInvalidSize = ORDER.requests().size();
        mockMvc.perform(get("/api/seller/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerCookie)
                        .param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(beforeInvalidSize, ORDER.requests().size());
    }

    @Test
    void exposesPublicProductLookupWithStorefrontFieldsOnly() throws Exception {
        UUID productId = UUID.randomUUID();
        PRODUCT.handle(request -> {
            assertEquals("POST", request.method());
            assertEquals("/api/products/lookup", request.path());
            assertTrue(request.body().contains(productId.toString()));
            return Response.ok("""
                    {"items":[%s]}
                    """.formatted(productJson(productId)));
        });

        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":["%s"]}
                                """.formatted(productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(productId.toString()))
                .andExpect(jsonPath("$.items[0].unitPrice").value(21.25))
                .andExpect(jsonPath("$.items[0].sellerId").value(SELLER_ID.toString()))
                .andExpect(jsonPath("$.items[0].version").doesNotExist())
                .andExpect(jsonPath("$.items[0].stockVersion").doesNotExist())
                .andExpect(jsonPath("$.items[0].lowStockThreshold").doesNotExist())
                .andExpect(jsonPath("$.items[0].createdAt").doesNotExist());

        int beforeInvalid = PRODUCT.requests().size();
        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":[]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(beforeInvalid, PRODUCT.requests().size());

        String tooManyIds = java.util.stream.IntStream.range(0, 201)
                .mapToObj(index -> "\"" + UUID.randomUUID() + "\"")
                .collect(java.util.stream.Collectors.joining(","));
        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productIds\":[" + tooManyIds + "]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(beforeInvalid, PRODUCT.requests().size());

        PRODUCT.handle(request -> Response.ok("""
                {"items":null}
                """));
        mockMvc.perform(post("/api/products/lookup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productIds":["%s"]}
                                """.formatted(productId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void returnsUnifiedErrorsForMalformedRequestsAndMissingSessions() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(post("/api/seller/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"seller@example.com"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertTrue(SELLER.requests().isEmpty());

        mockMvc.perform(get("/api/products/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        mockMvc.perform(get("/api/products").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertTrue(PRODUCT.requests().isEmpty());

        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(ORDER.requests().isEmpty());
    }

    @Test
    void exposesHealthAndCorsConfiguration() throws Exception {
        mockMvc.perform(get("/healthz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk());

        mockMvc.perform(options("/api/products")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin",
                        "http://localhost:5173"
                ));
        mockMvc.perform(options("/api/products")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "Content-Type, Idempotency-Key"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Headers",
                        containsString("Idempotency-Key")
                ));
        mockMvc.perform(options("/api/orders")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Access-Control-Allow-Origin",
                        "http://localhost:5173"
                ))
                .andExpect(header().string(
                        "Access-Control-Allow-Headers",
                        org.hamcrest.Matchers.containsStringIgnoringCase("Authorization")
                ));
    }

    @Test
    void rejectsDisallowedCorsOrigin() throws Exception {
        mockMvc.perform(options("/api/products")
                        .header("Origin", "http://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void refreshesCustomerSessionWithRotatedTokensAndRejectsReplay() throws Exception {
        UUID customerId = UUID.randomUUID();
        long authVersion = 4L;
        String auth = customerAuthJson(customerId, "alice@example.com", "Alice", authVersion);
        AtomicInteger rotateCalls = new AtomicInteger();
        AtomicReference<JsonNode> rotateBody = new AtomicReference<>();
        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/customers/authenticate")) {
                return Response.ok(auth);
            }
            if (route.equals("POST /v1/customers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/customers/auth-sessions/rotate")) {
                rotateBody.set(JSON.readTree(request.body()));
                if (rotateCalls.incrementAndGet() == 1) {
                    return Response.ok(auth);
                }
                return new Response(401, problem("invalid_refresh_token", "Refresh token is invalid"));
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));

        MvcResult login = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alice@example.com","password":"secret123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String oldRefresh = cookieValue(login, AuthCookieService.REFRESH_COOKIE);
        JwtTokenService.RefreshClaims oldClaims = jwtTokenService.parseRefreshToken(oldRefresh);

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, oldRefresh)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_refresh_token=")))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtTokenService.accessTtl().toSeconds()))
                .andExpect(jsonPath("$.customer.customerId").value(customerId.toString()))
                .andExpect(jsonPath("$.customer.email").value("alice@example.com"))
                .andReturn();
        assertRefreshCookie(refreshed, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        String newAccess = JSON.readTree(refreshed.getResponse().getContentAsString())
                .get("accessToken")
                .asString();
        String newRefresh = cookieValue(refreshed, AuthCookieService.REFRESH_COOKIE);
        assertNotEquals(oldRefresh, newRefresh);
        assertNotEquals(JSON.readTree(login.getResponse().getContentAsString()).get("accessToken").asString(), newAccess);

        JsonNode rotate = rotateBody.get();
        assertEquals(customerId.toString(), rotate.get("customerId").asString());
        assertEquals(oldClaims.sessionId().toString(), rotate.get("sessionId").asString());
        assertEquals(oldClaims.tokenId().toString(), rotate.get("oldTokenId").asString());
        UUID newTokenId = UUID.fromString(rotate.get("newTokenId").asString());
        assertNotEquals(oldClaims.tokenId(), newTokenId);
        assertEquals(authVersion, rotate.get("authVersion").asLong());
        assertTrue(Instant.parse(rotate.get("newExpiresAt").asString()).isAfter(Instant.now()));

        Jwt newAccessJwt = jwtTokenService.accessTokenDecoder().decode(newAccess);
        assertEquals(customerId.toString(), newAccessJwt.getSubject());
        assertEquals("customer", newAccessJwt.getClaimAsString("role"));
        assertEquals("access", newAccessJwt.getClaimAsString("typ"));
        assertEquals(oldClaims.sessionId().toString(), newAccessJwt.getClaimAsString("sid"));
        assertEquals(authVersion, ((Number) newAccessJwt.getClaim("ver")).longValue());
        JwtTokenService.RefreshClaims newClaims = jwtTokenService.parseRefreshToken(newRefresh);
        assertEquals(customerId, newClaims.subjectId());
        assertEquals("customer", newClaims.role());
        assertEquals(oldClaims.sessionId(), newClaims.sessionId());
        assertEquals(newTokenId, newClaims.tokenId());
        assertEquals(authVersion, newClaims.authVersion());

        MvcResult replayed = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, oldRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(replayed, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        assertEquals(2, rotateCalls.get());
    }

    @Test
    void rejectsInvalidExpiredOrMissingCustomerRefreshCookies() throws Exception {
        int requestsBefore = CUSTOMER.requests().size();

        MvcResult missing = mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(missing, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);

        MvcResult invalid = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, "not-a-refresh-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(invalid, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);

        Instant past = Instant.now().minus(jwtTokenService.refreshTtl()).minusSeconds(120);
        JwtTokenService.TokenPair expired = jwtTokenService.issue(
                UUID.randomUUID(),
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                past
        );
        MvcResult expiredResult = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, expired.refreshToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(expiredResult, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);

        JwtTokenService.TokenPair sellerToken = jwtTokenService.issue(
                UUID.randomUUID(),
                "seller",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        MvcResult wrongRole = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, sellerToken.refreshToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(wrongRole, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);

        JwtTokenService.TokenPair accessTokenPair = jwtTokenService.issue(
                UUID.randomUUID(),
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        MvcResult accessTokenAsRefresh = mockMvc.perform(post("/api/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.REFRESH_COOKIE, accessTokenPair.accessToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                accessTokenAsRefresh,
                AuthCookieService.REFRESH_COOKIE,
                AuthCookieService.REFRESH_PATH
        );

        assertEquals(requestsBefore, CUSTOMER.requests().size());
    }

    @Test
    void refreshesSellerSessionAndRejectsInvalidSellerRefreshCookies() throws Exception {
        UUID sellerId = UUID.randomUUID();
        long authVersion = 6L;
        String sellerAuth = sellerAuthJson(sellerId, "Demo Seller", "seller@example.com", authVersion);
        AtomicInteger rotateCalls = new AtomicInteger();
        AtomicReference<JsonNode> rotateBody = new AtomicReference<>();
        SELLER.handle(withActiveAuthState("sellers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/sellers/authenticate")) {
                return Response.ok(sellerAuth);
            }
            if (route.equals("POST /v1/sellers/auth-sessions")) {
                return new Response(204, "");
            }
            if (route.equals("POST /v1/sellers/auth-sessions/rotate")) {
                rotateBody.set(JSON.readTree(request.body()));
                if (rotateCalls.incrementAndGet() == 1) {
                    return Response.ok(sellerAuth);
                }
                return new Response(401, problem("invalid_refresh_token", "Refresh token is invalid"));
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        }));

        MvcResult login = mockMvc.perform(post("/api/seller/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"seller@example.com","password":"seller-secret"}
                                """))
                .andExpect(status().isOk())
                .andReturn();
        String oldRefresh = cookieValue(login, AuthCookieService.SELLER_REFRESH_COOKIE);
        JwtTokenService.RefreshClaims oldClaims = jwtTokenService.parseRefreshToken(oldRefresh);

        MvcResult refreshed = mockMvc.perform(post("/api/seller/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, oldRefresh)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("bff_seller_refresh_token=")))
                .andExpect(header().string(
                        HttpHeaders.SET_COOKIE,
                        org.hamcrest.Matchers.not(containsString("bff_refresh_token="))
                ))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(jwtTokenService.accessTtl().toSeconds()))
                .andExpect(jsonPath("$.seller.sellerId").value(sellerId.toString()))
                .andExpect(jsonPath("$.seller.email").value("seller@example.com"))
                .andReturn();
        assertRefreshCookie(
                refreshed,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        String newAccess = JSON.readTree(refreshed.getResponse().getContentAsString())
                .get("accessToken")
                .asString();
        String newRefresh = cookieValue(refreshed, AuthCookieService.SELLER_REFRESH_COOKIE);
        assertNotEquals(oldRefresh, newRefresh);

        JsonNode rotate = rotateBody.get();
        assertEquals(sellerId.toString(), rotate.get("sellerId").asString());
        assertEquals(oldClaims.sessionId().toString(), rotate.get("sessionId").asString());
        assertEquals(oldClaims.tokenId().toString(), rotate.get("oldTokenId").asString());
        UUID newTokenId = UUID.fromString(rotate.get("newTokenId").asString());
        assertNotEquals(oldClaims.tokenId(), newTokenId);
        assertEquals(authVersion, rotate.get("authVersion").asLong());
        assertTrue(Instant.parse(rotate.get("newExpiresAt").asString()).isAfter(Instant.now()));
        Jwt newAccessJwt = jwtTokenService.accessTokenDecoder().decode(newAccess);
        assertEquals(sellerId.toString(), newAccessJwt.getSubject());
        assertEquals("seller", newAccessJwt.getClaimAsString("role"));
        assertEquals("access", newAccessJwt.getClaimAsString("typ"));
        assertEquals(oldClaims.sessionId().toString(), newAccessJwt.getClaimAsString("sid"));
        assertEquals(authVersion, ((Number) newAccessJwt.getClaim("ver")).longValue());
        JwtTokenService.RefreshClaims newClaims = jwtTokenService.parseRefreshToken(newRefresh);
        assertEquals(sellerId, newClaims.subjectId());
        assertEquals("seller", newClaims.role());
        assertEquals(oldClaims.sessionId(), newClaims.sessionId());
        assertEquals(newTokenId, newClaims.tokenId());
        assertEquals(authVersion, newClaims.authVersion());

        MvcResult replayed = mockMvc.perform(post("/api/seller/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, oldRefresh)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                replayed,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        assertEquals(2, rotateCalls.get());

        MvcResult missing = mockMvc.perform(post("/api/seller/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                missing,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );

        MvcResult invalid = mockMvc.perform(post("/api/seller/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, "not-a-refresh-token")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                invalid,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );

        Instant past = Instant.now().minus(jwtTokenService.refreshTtl()).minusSeconds(120);
        JwtTokenService.TokenPair expired = jwtTokenService.issue(
                UUID.randomUUID(),
                "seller",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                past
        );
        MvcResult expiredResult = mockMvc.perform(post("/api/seller/auth/refresh")
                        .cookie(new Cookie(AuthCookieService.SELLER_REFRESH_COOKIE, expired.refreshToken())))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                expiredResult,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );

        JwtTokenService.TokenPair customerToken = jwtTokenService.issue(
                UUID.randomUUID(),
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        MvcResult wrongRole = mockMvc.perform(post("/api/seller/auth/refresh")
                        .cookie(new Cookie(
                                AuthCookieService.SELLER_REFRESH_COOKIE,
                                customerToken.refreshToken()
                        )))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andReturn();
        assertClearedCookie(
                wrongRole,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        assertEquals(2, rotateCalls.get());
    }

    @Test
    void changesCustomerPasswordWithJwt() throws Exception {
        UUID customerId = UUID.randomUUID();
        String token = customerToken(customerId);
        AtomicInteger changeCalls = new AtomicInteger();
        AtomicReference<StubHttpServer.Request> changeRequest = new AtomicReference<>();
        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            if (request.method().equals("PUT")
                    && request.path().equals("/v1/customers/" + customerId + "/password")) {
                changeCalls.incrementAndGet();
                changeRequest.set(request);
                return new Response(204, "");
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));

        mockMvc.perform(put("/api/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(0, changeCalls.get());

        mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"12345"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"","newPassword":"new-pass"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(0, changeCalls.get());

        MvcResult changed = mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(changed, AuthCookieService.REFRESH_COOKIE, AuthCookieService.REFRESH_PATH);
        assertEquals(1, changeCalls.get());
        StubHttpServer.Request passwordRequest = changeRequest.get();
        assertEquals("Bearer local-dev-token", passwordRequest.header("authorization"));
        JsonNode passwordBody = JSON.readTree(passwordRequest.body());
        assertEquals("old-pass", passwordBody.get("currentPassword").asString());
        assertEquals("new-pass", passwordBody.get("newPassword").asString());

        CUSTOMER.handle(withActiveAuthState("customers", request -> new Response(
                400,
                problem("invalid_current_password", "Current password is incorrect")
        )));
        mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"wrong-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_current_password"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        CUSTOMER.handle(withActiveAuthState("customers", request -> new Response(
                404,
                problem("customer_not_found", "Customer not found")
        )));
        mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("customer_not_found"));

        CUSTOMER.handle(withActiveAuthState("customers", request -> new Response(
                500,
                "{\"error\":\"down\"}"
        )));
        mockMvc.perform(put("/api/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("upstream_error"));
    }

    @Test
    void changesSellerPasswordWithJwt() throws Exception {
        UUID sellerId = UUID.randomUUID();
        String token = sellerToken(sellerId);
        AtomicInteger changeCalls = new AtomicInteger();
        AtomicReference<StubHttpServer.Request> changeRequest = new AtomicReference<>();
        SELLER.handle(withActiveAuthState("sellers", request -> {
            if (request.method().equals("PUT")
                    && request.path().equals("/v1/sellers/" + sellerId + "/password")) {
                changeCalls.incrementAndGet();
                changeRequest.set(request);
                return new Response(204, "");
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        }));

        mockMvc.perform(put("/api/seller/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertEquals(0, changeCalls.get());

        mockMvc.perform(put("/api/seller/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"12345"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
        assertEquals(0, changeCalls.get());

        MvcResult changed = mockMvc.perform(put("/api/seller/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isNoContent())
                .andReturn();
        assertClearedCookie(
                changed,
                AuthCookieService.SELLER_REFRESH_COOKIE,
                AuthCookieService.SELLER_REFRESH_PATH
        );
        assertEquals(1, changeCalls.get());
        StubHttpServer.Request passwordRequest = changeRequest.get();
        assertEquals("Bearer local-dev-token", passwordRequest.header("authorization"));
        JsonNode passwordBody = JSON.readTree(passwordRequest.body());
        assertEquals("old-pass", passwordBody.get("currentPassword").asString());
        assertEquals("new-pass", passwordBody.get("newPassword").asString());

        SELLER.handle(withActiveAuthState("sellers", request -> new Response(
                400,
                problem("invalid_current_password", "Current password is incorrect")
        )));
        mockMvc.perform(put("/api/seller/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"wrong-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid_current_password"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        SELLER.handle(withActiveAuthState("sellers", request -> new Response(
                500,
                "{\"error\":\"down\"}"
        )));
        mockMvc.perform(put("/api/seller/me/password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"currentPassword":"old-pass","newPassword":"new-pass"}
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("upstream_error"));
    }

    @Test
    void enforcesJwtAuthenticationAndRoleIsolation() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        String customerToken = customerToken(customerId);
        String sellerToken = sellerToken(sellerId);

        mockMvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(
                        HttpHeaders.CONTENT_TYPE,
                        containsString("application/problem+json")
                ))
                .andExpect(jsonPath("$.code").value("unauthorized"));

        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        JwtTokenService.TokenPair expired = jwtTokenService.issue(
                customerId,
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now().minus(jwtTokenService.accessTtl()).minusSeconds(120)
        );
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expired.accessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        JwtTokenService.TokenPair pair = jwtTokenService.issue(
                customerId,
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        );
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + pair.refreshToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        int sellerRequestsBefore = SELLER.requests().size();
        mockMvc.perform(get("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        assertEquals(sellerRequestsBefore, SELLER.requests().size());

        int customerRequestsBefore = CUSTOMER.requests().size();
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        assertEquals(customerRequestsBefore, CUSTOMER.requests().size());

        mockMvc.perform(get("/api/admin/customers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertTrue(CUSTOMER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/customers")));
    }

    @Test
    void callsDirectoryAuthStateAndRejectsInactiveOrFailingSessions() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        UUID customerSessionId = UUID.randomUUID();
        UUID sellerSessionId = UUID.randomUUID();
        long customerAuthVersion = 5L;
        long sellerAuthVersion = 8L;
        String customerAccessToken = jwtTokenService.issue(
                customerId,
                "customer",
                customerSessionId,
                UUID.randomUUID(),
                customerAuthVersion,
                Instant.now()
        ).accessToken();
        String sellerAccessToken = jwtTokenService.issue(
                sellerId,
                "seller",
                sellerSessionId,
                UUID.randomUUID(),
                sellerAuthVersion,
                Instant.now()
        ).accessToken();
        String customer = customerJson(customerId, "alice@example.com", "Alice");
        String seller = sellerJson(sellerId, "Demo Seller", "seller@example.com");

        AtomicReference<StubHttpServer.Request> customerStateRequest = new AtomicReference<>();
        CUSTOMER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/customers/auth-state")) {
                customerStateRequest.set(request);
                return Response.ok("{\"active\":false}");
            }
            if (route.equals("GET /v1/customers/" + customerId)) {
                return Response.ok(customer);
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        });
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertAuthStateRequest(
                customerStateRequest.get(),
                "customerId",
                customerId,
                customerSessionId,
                customerAuthVersion
        );
        assertTrue(CUSTOMER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/customers/" + customerId)));

        AtomicReference<StubHttpServer.Request> sellerStateRequest = new AtomicReference<>();
        SELLER.handle(request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("POST /v1/sellers/auth-state")) {
                sellerStateRequest.set(request);
                return Response.ok("{\"active\":false}");
            }
            if (route.equals("GET /v1/sellers/" + sellerId)) {
                return Response.ok(seller);
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        });
        mockMvc.perform(get("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        assertAuthStateRequest(
                sellerStateRequest.get(),
                "sellerId",
                sellerId,
                sellerSessionId,
                sellerAuthVersion
        );
        assertTrue(SELLER.requests().stream().noneMatch(request ->
                request.path().equals("/v1/sellers/" + sellerId)));

        CUSTOMER.handle(request -> {
            if (request.method().equals("POST")
                    && request.path().equals("/v1/customers/auth-state")) {
                return new Response(500, "{\"error\":\"down\"}");
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        });
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccessToken))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("upstream_error"));

        CUSTOMER.handle(withActiveAuthState("customers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /v1/customers/" + customerId)) {
                return Response.ok(customer);
            }
            return new Response(404, problem("customer_not_found", "Customer not found"));
        }));
        SELLER.handle(withActiveAuthState("sellers", request -> {
            String route = request.method() + " " + request.path();
            if (route.equals("GET /v1/sellers/" + sellerId)) {
                return Response.ok(seller);
            }
            return new Response(404, problem("seller_not_found", "Seller not found"));
        }));
        mockMvc.perform(get("/api/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(customerId.toString()));
        mockMvc.perform(get("/api/seller/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sellerId").value(sellerId.toString()));
        StubHttpServer.Request activeCustomerState = CUSTOMER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/customers/auth-state"))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertAuthStateRequest(
                activeCustomerState,
                "customerId",
                customerId,
                customerSessionId,
                customerAuthVersion
        );
        StubHttpServer.Request activeSellerState = SELLER.requests().stream()
                .filter(request -> request.method().equals("POST")
                        && request.path().equals("/v1/sellers/auth-state"))
                .reduce((first, second) -> second)
                .orElseThrow();
        assertAuthStateRequest(
                activeSellerState,
                "sellerId",
                sellerId,
                sellerSessionId,
                sellerAuthVersion
        );
    }

    @Test
    void validatesAdminSessionCookieAndPropagatesAdminCreateErrors() throws Exception {
        mockMvc.perform(get("/api/admin/auth/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));
        mockMvc.perform(get("/api/admin/auth/session")
                        .cookie(new Cookie(SessionService.ADMIN_COOKIE, "bad-cookie")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"));

        Cookie adminCookie = adminCookie();
        mockMvc.perform(get("/api/admin/auth/session").cookie(adminCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true));

        CUSTOMER.handle(request -> {
            assertEquals("POST", request.method());
            assertEquals("/v1/customers", request.path());
            JsonNode body = JSON.readTree(request.body());
            assertEquals("missing-password@example.com", body.get("email").asString());
            assertFalse(body.has("password"));
            return new Response(400, problem("validation_error", "password: must not be blank"));
        });
        mockMvc.perform(post("/api/admin/customers")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"missing-password@example.com","name":"No Password"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));

        SELLER.handle(request -> {
            assertEquals("POST", request.method());
            assertEquals("/v1/sellers", request.path());
            JsonNode body = JSON.readTree(request.body());
            assertEquals("admin-pass", body.get("password").asString());
            return new Response(400, problem("validation_error", "email: must be well-formed"));
        });
        mockMvc.perform(post("/api/admin/sellers")
                        .cookie(adminCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Shop","email":"bad","password":"admin-pass"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_error"));
    }

    private void assertAuthStateRequest(
            StubHttpServer.Request request,
            String idField,
            UUID subjectId,
            UUID sessionId,
            long authVersion
    ) throws Exception {
        assertNotNull(request);
        assertEquals("Bearer local-dev-token", request.header("authorization"));
        JsonNode body = JSON.readTree(request.body());
        assertEquals(subjectId.toString(), body.get(idField).asString());
        assertEquals(sessionId.toString(), body.get("sessionId").asString());
        assertEquals(authVersion, body.get("authVersion").asLong());
    }

    private String customerToken(UUID customerId) {
        return jwtTokenService.issue(
                customerId,
                "customer",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        ).accessToken();
    }

    private String sellerToken(UUID sellerId) {
        return jwtTokenService.issue(
                sellerId,
                "seller",
                UUID.randomUUID(),
                UUID.randomUUID(),
                0L,
                Instant.now()
        ).accessToken();
    }

    private Cookie adminCookie() {
        return new Cookie(
                SessionService.ADMIN_COOKIE,
                sessionService.adminCookie().getValue()
        );
    }

    private static StubHttpServer.Handler withActiveAuthState(
            String resource,
            StubHttpServer.Handler delegate
    ) {
        return request -> {
            if (request.method().equals("POST")
                    && request.path().equals("/v1/" + resource + "/auth-state")) {
                return Response.ok("{\"active\":true}");
            }
            return delegate.handle(request);
        };
    }

    private static int countRequests(StubHttpServer stub, String method, String path) {
        return (int) stub.requests().stream()
                .filter(request -> request.method().equals(method) && request.path().equals(path))
                .count();
    }

    private void assertRefreshCookie(MvcResult result, String name, String path) {
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        assertTrue(setCookie.startsWith(name + "="), "Unexpected Set-Cookie: " + setCookie);
        assertTrue(setCookie.contains("HttpOnly"), "Expected HttpOnly: " + setCookie);
        assertTrue(setCookie.contains("SameSite=Lax"), "Expected SameSite=Lax: " + setCookie);
        assertTrue(setCookie.contains("Path=" + path), "Expected Path=" + path + ": " + setCookie);
        assertTrue(setCookie.contains("Max-Age="), "Expected Max-Age: " + setCookie);
        assertFalse(setCookie.contains("Max-Age=0"), "Expected non-zero Max-Age: " + setCookie);
        assertFalse(setCookie.contains("bff_session="), "Unexpected legacy cookie: " + setCookie);
        assertFalse(setCookie.contains("bff_seller_session="), "Unexpected legacy cookie: " + setCookie);
    }

    private void assertClearedCookie(MvcResult result, String name, String path) {
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        assertTrue(setCookie.startsWith(name + "="), "Unexpected Set-Cookie: " + setCookie);
        assertTrue(setCookie.contains("Max-Age=0"), "Expected Max-Age=0: " + setCookie);
        assertTrue(setCookie.contains("Path=" + path), "Expected Path=" + path + ": " + setCookie);
        assertTrue(setCookie.contains("HttpOnly"), "Expected HttpOnly: " + setCookie);
        assertTrue(setCookie.contains("SameSite=Lax"), "Expected SameSite=Lax: " + setCookie);
    }

    private String cookieValue(MvcResult result, String name) {
        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertNotNull(setCookie);
        String prefix = name + "=";
        assertTrue(setCookie.startsWith(prefix), "Unexpected Set-Cookie: " + setCookie);
        String rest = setCookie.substring(prefix.length());
        int separator = rest.indexOf(';');
        return separator >= 0 ? rest.substring(0, separator) : rest;
    }

    private static String customerAuthJson(
            UUID customerId,
            String email,
            String name,
            long authVersion
    ) {
        return """
                {
                  "customerId":"%s",
                  "email":"%s",
                  "name":"%s",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z",
                  "authVersion":%d
                }
                """.formatted(customerId, email, name, authVersion);
    }

    private static String sellerAuthJson(
            UUID sellerId,
            String name,
            String email,
            long authVersion
    ) {
        return """
                {
                  "sellerId":"%s",
                  "name":"%s",
                  "email":"%s",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z",
                  "authVersion":%d
                }
                """.formatted(sellerId, name, email, authVersion);
    }

    private static String problem(String code, String detail) {
        return """
                {"type":"about:blank","title":"Error","status":400,"detail":"%s","code":"%s"}
                """.formatted(detail, code);
    }

    private static String sellerJson(UUID sellerId, String name, String email) {
        return """
                {
                  "sellerId":"%s",
                  "name":"%s",
                  "email":"%s",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(sellerId, name, email);
    }

    private static String customerJson(UUID customerId, String email, String name) {
        return """
                {
                  "customerId":"%s",
                  "email":"%s",
                  "name":"%s",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(customerId, email, name);
    }

    private static String productJson(UUID productId) {
        return productJson(productId, "USD", true, 100);
    }

    private static String productJson(
            UUID productId,
            String currency,
            boolean active,
            int availableQuantity
    ) {
        return """
                {
                  "id":"%s",
                  "sku":"COFFEE",
                  "sellerId":"%s",
                  "name":"Coffee",
                  "description":"Roasted coffee beans",
                  "unitPrice":21.25,
                  "currency":"%s",
                  "active":%s,
                  "availableQuantity":%d,
                  "lowStockThreshold":10,
                  "lowStock":false,
                  "stockVersion":0,
                  "version":0,
                  "createdAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(productId, SELLER_ID, currency, active, availableQuantity);
    }

    private static String cartItemJson(UUID productId, int quantity) {
        return """
                {
                  "productId":"%s",
                  "quantity":%d,
                  "addedAt":"2026-01-01T00:00:00Z",
                  "updatedAt":"2026-01-02T00:00:00Z"
                }
                """.formatted(productId, quantity);
    }

    private static String cartSnapshotJson(
            UUID customerId,
            String currency,
            String itemsJson,
            int totalQuantity,
            String updatedAt
    ) {
        return """
                {
                  "customerId":"%s",
                  "currency":%s,
                  "items":[%s],
                  "totalQuantity":%d,
                  "updatedAt":%s
                }
                """.formatted(
                customerId,
                jsonString(currency),
                itemsJson,
                totalQuantity,
                jsonString(updatedAt)
        );
    }

    private static String jsonString(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private static String productStockJson(UUID productId) {
        return """
                {
                  "productId":"%s",
                  "onHand":15,
                  "reserved":0,
                  "available":15,
                  "lowStockThreshold":10,
                  "lowStock":false,
                  "stockVersion":1,
                  "updatedAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(productId);
    }

    private static String paymentMethodJson(
            UUID paymentMethodId,
            UUID customerId,
            String status,
            boolean isDefault
    ) {
        return """
                {
                  "id":"%s",
                  "customerId":"%s",
                  "brand":"visa",
                  "last4":"4242",
                  "expMonth":12,
                  "expYear":2030,
                  "status":"%s",
                  "mandateId":null,
                  "nextAction":null,
                  "isDefault":%s,
                  "createdAt":"2026-01-01T00:00:00Z",
                  "revokedAt":null
                }
                """.formatted(paymentMethodId, customerId, status, isDefault);
    }

    private static String orderJson(UUID orderId, UUID customerId, UUID paymentMethodId, String status) {
        return """
                {
                  "id":"%s",
                  "customerId":"%s",
                  "paymentMethodId":"%s",
                  "status":"%s",
                  "currency":"USD",
                  "totalAmount":42.50,
                  "createdAt":"2026-01-01T00:00:00Z",
                  "cancellationReason":null,
                  "items":[
                    {
                      "lineNumber":1,
                      "productId":"%s",
                      "productName":"Coffee",
                      "quantity":2,
                      "unitPrice":21.25
                    }
                  ]
                }
                """.formatted(orderId, customerId, paymentMethodId, status, COFFEE_ID);
    }

    private static String orderPageJson(UUID orderId, UUID customerId, UUID paymentMethodId) {
        return """
                {
                  "items":[{
                    "id":"%s",
                    "customerId":"%s",
                    "paymentMethodId":"%s",
                    "status":"PENDING",
                    "currency":"USD",
                    "totalAmount":42.50,
                    "createdAt":"2026-01-01T00:00:00Z",
                    "cancellationReason":null
                  }],
                  "page":0,
                  "size":20,
                  "totalElements":1,
                  "totalPages":1
                }
                """.formatted(orderId, customerId, paymentMethodId);
    }

    private static String paymentJson(UUID paymentId, UUID orderId, UUID customerId, String status) {
        return paymentJson(paymentId, orderId, customerId, status, null);
    }

    private static String paymentJson(
            UUID paymentId,
            UUID orderId,
            UUID customerId,
            String status,
            String declineCode
    ) {
        return """
                {
                  "paymentId":"%s",
                  "orderId":"%s",
                  "customerId":"%s",
                  "status":"%s",
                  "amount":42.50,
                  "currency":"USD",
                  "paymentMethodId":null,
                  "cardBrand":"visa",
                  "cardLast4":"4242",
                  "declineCode":%s,
                  "lastError":"internal gateway detail",
                  "gatewayReference":"gw_test",
                  "attemptCount":1,
                  "reconciliationAttemptCount":0,
                  "manualRetryCount":0,
                  "manualReconciliationSince":null,
                  "createdAt":"2026-01-01T00:00:00Z",
                  "completedAt":null
                }
                """.formatted(
                paymentId,
                orderId,
                customerId,
                status,
                jsonString(declineCode)
        );
    }

    private static String notificationJson(
            UUID notificationId,
            UUID orderId,
            UUID customerId,
            String status,
            String readAt
    ) {
        return """
                {
                  "id":"%s",
                  "orderId":"%s",
                  "paymentId":null,
                  "customerId":"%s",
                  "channel":"EMAIL",
                  "type":"ORDER_CREATED",
                  "recipient":"customer@example.com",
                  "subject":"Order received",
                  "body":"Hello",
                  "status":"%s",
                  "attemptCount":1,
                  "lastError":"internal delivery warning",
                  "createdAt":"2026-01-01T00:00:00Z",
                  "acceptedAt":null,
                  "sentAt":null,
                  "readAt":%s
                }
                """.formatted(
                notificationId,
                orderId,
                customerId,
                status,
                readAt == null ? "null" : "\"" + readAt + "\""
        );
    }

    private static String notificationPageJson(String notification) {
        return """
                {
                  "items":[%s],
                  "page":0,
                  "size":20,
                  "totalElements":1,
                  "totalPages":1
                }
                """.formatted(notification);
    }

    private static String manualQueueItemJson(UUID paymentId) {
        return """
                {
                  "paymentId":"%s",
                  "orderId":"%s",
                  "status":"MANUAL_RECONCILIATION_REQUIRED",
                  "attemptCount":1,
                  "reconciliationAttemptCount":1,
                  "manualRetryCount":0,
                  "manualReconciliationSince":"2026-01-01T00:00:00Z",
                  "amount":42.50,
                  "currency":"USD",
                  "lastError":"ambiguous",
                  "createdAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(paymentId, UUID.randomUUID());
    }

    private static String manualResultJson(UUID paymentId) {
        return """
                {
                  "paymentId":"%s",
                  "orderId":"%s",
                  "status":"MANUAL_RECONCILIATION_REQUIRED",
                  "outcome":"LOOKED_UP",
                  "manualRetryCount":0,
                  "manualReconciliationSince":"2026-01-01T00:00:00Z",
                  "amount":42.50,
                  "currency":"USD",
                  "message":"No charge found",
                  "createdAt":"2026-01-01T00:00:00Z"
                }
                """.formatted(paymentId, UUID.randomUUID());
    }
}
