package com.example.seller.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SellerAuthInterceptorTest {

    private static final String TOKEN = "local-dev-token";

    @Test
    void allowsRequestsWithConfiguredBearerToken() throws Exception {
        SellerAuthInterceptor interceptor = new SellerAuthInterceptor(TOKEN);
        MockHttpServletRequest request = requestWithAuthorization("Bearer " + TOKEN);

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void allowsRequestsWithCustomConfiguredBearerToken() throws Exception {
        SellerAuthInterceptor interceptor = new SellerAuthInterceptor("custom-token");
        MockHttpServletRequest request = requestWithAuthorization("Bearer custom-token");

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
    }

    @Test
    void rejectsMissingAuthorizationHeader() {
        SellerAuthInterceptor interceptor = new SellerAuthInterceptor(TOKEN);

        assertThrows(
                SellerUnauthorizedException.class,
                () -> interceptor.preHandle(
                        new MockHttpServletRequest(),
                        new MockHttpServletResponse(),
                        new Object()
                )
        );
    }

    @Test
    void rejectsWrongTokenSchemeOrFormatting() {
        SellerAuthInterceptor interceptor = new SellerAuthInterceptor(TOKEN);

        for (String authorization : new String[]{
                "Bearer wrong-token",
                "bearer " + TOKEN,
                "Basic " + TOKEN,
                TOKEN,
                "Bearer " + TOKEN + " ",
                "Bearer " + TOKEN + " extra"
        }) {
            assertThrows(
                    SellerUnauthorizedException.class,
                    () -> interceptor.preHandle(
                            requestWithAuthorization(authorization),
                            new MockHttpServletResponse(),
                            new Object()
                    ),
                    "Expected rejection for Authorization: " + authorization
            );
        }
    }

    @Test
    void skipsAuthWhenConfiguredTokenIsBlank() throws Exception {
        for (String token : new String[]{null, "", "   "}) {
            SellerAuthInterceptor interceptor = new SellerAuthInterceptor(token);

            assertTrue(
                    interceptor.preHandle(
                            new MockHttpServletRequest(),
                            new MockHttpServletResponse(),
                            new Object()
                    )
            );
        }
    }

    private MockHttpServletRequest requestWithAuthorization(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", authorization);
        return request;
    }
}
