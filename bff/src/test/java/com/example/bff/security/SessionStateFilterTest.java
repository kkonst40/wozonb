package com.example.bff.security;

import com.example.bff.config.BffProperties;
import com.example.bff.upstream.CustomerClient;
import com.example.bff.upstream.SellerClient;
import com.example.bff.upstream.UpstreamFailureException;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SessionStateFilterTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final BffProperties properties = new BffProperties(
            "test-session-secret-value",
            Duration.ofDays(1),
            false,
            "admin-token",
            List.of("http://localhost:5173"),
            "2026-12",
            "test-bff-jwt-secret-at-least-32-bytes-long",
            Duration.ofMinutes(15),
            Duration.ofDays(7)
    );
    private final JwtTokenService jwtTokenService = new JwtTokenService(properties);
    private final CustomerClient customerClient = mock(CustomerClient.class);
    private final SellerClient sellerClient = mock(SellerClient.class);
    private final SecurityErrorHandler errorHandler = new SecurityErrorHandler(JSON);
    private final SessionStateFilter filter = new SessionStateFilter(
            customerClient,
            sellerClient,
            errorHandler
    );

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void forwardsActiveCustomerAndSellerSessions() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID customerSessionId = UUID.randomUUID();
        JwtAuthenticationToken customerAuth = authenticate(customerId, "customer", customerSessionId, 2L);
        when(customerClient.isAuthStateActive(customerId, customerSessionId, 2L)).thenReturn(true);

        MockHttpServletResponse customerResponse = new MockHttpServletResponse();
        AtomicBoolean customerChainCalled = new AtomicBoolean();
        filter.doFilter(request(), customerResponse, chain(customerChainCalled));

        assertTrue(customerChainCalled.get());
        assertEquals(200, customerResponse.getStatus());
        verify(customerClient).isAuthStateActive(customerId, customerSessionId, 2L);
        verify(sellerClient, never()).isAuthStateActive(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong()
        );

        UUID sellerId = UUID.randomUUID();
        UUID sellerSessionId = UUID.randomUUID();
        authenticate(sellerId, "seller", sellerSessionId, 4L);
        when(sellerClient.isAuthStateActive(sellerId, sellerSessionId, 4L)).thenReturn(true);

        MockHttpServletResponse sellerResponse = new MockHttpServletResponse();
        AtomicBoolean sellerChainCalled = new AtomicBoolean();
        filter.doFilter(request(), sellerResponse, chain(sellerChainCalled));

        assertTrue(sellerChainCalled.get());
        assertEquals(200, sellerResponse.getStatus());
        verify(sellerClient).isAuthStateActive(sellerId, sellerSessionId, 4L);
    }

    @Test
    void rejectsInactiveSessionsWithUnifiedUnauthorizedProblem() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID customerSessionId = UUID.randomUUID();
        authenticate(customerId, "customer", customerSessionId, 1L);
        when(customerClient.isAuthStateActive(customerId, customerSessionId, 1L)).thenReturn(false);

        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();
        filter.doFilter(request(), response, chain(chainCalled));

        assertFalse(chainCalled.get());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentType().startsWith("application/problem+json"));
        JsonNode body = JSON.readTree(response.getContentAsString());
        assertEquals("unauthorized", problemCode(body));
        assertEquals(401, body.get("status").asInt());
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        UUID sellerId = UUID.randomUUID();
        UUID sellerSessionId = UUID.randomUUID();
        authenticate(sellerId, "seller", sellerSessionId, 1L);
        when(sellerClient.isAuthStateActive(sellerId, sellerSessionId, 1L)).thenReturn(false);

        MockHttpServletResponse sellerResponse = new MockHttpServletResponse();
        filter.doFilter(request(), sellerResponse, chain(chainCalled));

        assertEquals(401, sellerResponse.getStatus());
        assertEquals(
                "unauthorized",
                problemCode(JSON.readTree(sellerResponse.getContentAsString()))
        );
    }

    @Test
    void mapsDirectoryFailuresToGatewayProblems() throws Exception {
        UUID customerId = UUID.randomUUID();
        UUID customerSessionId = UUID.randomUUID();
        authenticate(customerId, "customer", customerSessionId, 1L);
        doThrow(UpstreamFailureException.unavailable("customer-service"))
                .when(customerClient)
                .isAuthStateActive(customerId, customerSessionId, 1L);

        MockHttpServletResponse unavailable = new MockHttpServletResponse();
        filter.doFilter(request(), unavailable, chain(new AtomicBoolean()));
        assertEquals(503, unavailable.getStatus());
        assertEquals(
                "upstream_unavailable",
                problemCode(JSON.readTree(unavailable.getContentAsString()))
        );
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        authenticate(customerId, "customer", customerSessionId, 1L);
        doThrow(UpstreamFailureException.timeout("customer-service"))
                .when(customerClient)
                .isAuthStateActive(customerId, customerSessionId, 1L);
        MockHttpServletResponse timeout = new MockHttpServletResponse();
        filter.doFilter(request(), timeout, chain(new AtomicBoolean()));
        assertEquals(504, timeout.getStatus());
        assertEquals(
                "upstream_timeout",
                problemCode(JSON.readTree(timeout.getContentAsString()))
        );

        authenticate(customerId, "customer", customerSessionId, 1L);
        doThrow(UpstreamFailureException.upstreamError("customer-service", 500))
                .when(customerClient)
                .isAuthStateActive(customerId, customerSessionId, 1L);
        MockHttpServletResponse upstreamError = new MockHttpServletResponse();
        filter.doFilter(request(), upstreamError, chain(new AtomicBoolean()));
        assertEquals(502, upstreamError.getStatus());
        assertEquals(
                "upstream_error",
                problemCode(JSON.readTree(upstreamError.getContentAsString()))
        );
    }

    private static String problemCode(JsonNode body) {
        JsonNode code = body.get("code");
        if (code == null && body.get("properties") != null) {
            code = body.get("properties").get("code");
        }
        assertTrue(code != null && code.isString(), "Missing problem code in: " + body);
        return code.asString();
    }

    @Test
    void ignoresRequestsWithoutJwtAuthentication() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean();

        filter.doFilter(request(), response, chain(chainCalled));

        assertTrue(chainCalled.get());
        assertEquals(200, response.getStatus());
        verify(customerClient, never()).isAuthStateActive(
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyLong()
        );
    }

    private JwtAuthenticationToken authenticate(
            UUID subjectId,
            String role,
            UUID sessionId,
            long authVersion
    ) {
        JwtTokenService.TokenPair pair = jwtTokenService.issue(
                subjectId,
                role,
                sessionId,
                UUID.randomUUID(),
                authVersion,
                Instant.now()
        );
        Jwt jwt = jwtTokenService.accessTokenDecoder().decode(pair.accessToken());
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase())),
                jwt.getSubject()
        );
        SecurityContextHolder.getContext().setAuthentication(authentication);
        return authentication;
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("GET", "/api/me");
    }

    private static FilterChain chain(AtomicBoolean called) {
        return (request, response) -> called.set(true);
    }
}
