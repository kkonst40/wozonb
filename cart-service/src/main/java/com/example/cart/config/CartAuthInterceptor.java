package com.example.cart.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class CartAuthInterceptor implements HandlerInterceptor {

    private final String token;

    public CartAuthInterceptor(
            @Value("${app.cart.auth-token:local-dev-token}") String token
    ) {
        this.token = token;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {
        if (token == null || token.isBlank()) {
            return true;
        }
        String authorization = request.getHeader("Authorization");
        if (!("Bearer " + token).equals(authorization)) {
            throw new CartUnauthorizedException();
        }
        return true;
    }
}
