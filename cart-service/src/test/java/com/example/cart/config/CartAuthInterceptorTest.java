package com.example.cart.config;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CartAuthInterceptorTest {

    @Test
    void acceptsExactBearerToken() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer local-dev-token");
        CartAuthInterceptor interceptor = new CartAuthInterceptor("local-dev-token");

        assertTrue(interceptor.preHandle(request, null, new Object()));
    }

    @Test
    void rejectsMissingOrWrongAuthorization() {
        CartAuthInterceptor interceptor = new CartAuthInterceptor("local-dev-token");

        HttpServletRequest missingHeader = mock(HttpServletRequest.class);
        when(missingHeader.getHeader("Authorization")).thenReturn(null);
        assertThrows(CartUnauthorizedException.class,
                () -> interceptor.preHandle(missingHeader, null, new Object()));

        HttpServletRequest wrongToken = mock(HttpServletRequest.class);
        when(wrongToken.getHeader("Authorization")).thenReturn("Bearer wrong-token");
        assertThrows(CartUnauthorizedException.class,
                () -> interceptor.preHandle(wrongToken, null, new Object()));

        HttpServletRequest bareToken = mock(HttpServletRequest.class);
        when(bareToken.getHeader("Authorization")).thenReturn("local-dev-token");
        assertThrows(CartUnauthorizedException.class,
                () -> interceptor.preHandle(bareToken, null, new Object()));
    }

    @Test
    void blankConfiguredTokenDisablesAuthentication() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("Authorization")).thenReturn(null);
        CartAuthInterceptor interceptor = new CartAuthInterceptor(" ");

        assertTrue(interceptor.preHandle(request, null, new Object()));
    }
}
