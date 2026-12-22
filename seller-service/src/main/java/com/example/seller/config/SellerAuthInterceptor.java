package com.example.seller.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class SellerAuthInterceptor implements HandlerInterceptor {

    private final String token;

    public SellerAuthInterceptor(
            @Value("${app.seller.auth-token:local-dev-token}") String token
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
            throw new SellerUnauthorizedException();
        }
        return true;
    }
}
