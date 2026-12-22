package com.example.cart.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CartWebConfiguration implements WebMvcConfigurer {

    private final CartAuthInterceptor cartAuthInterceptor;

    public CartWebConfiguration(CartAuthInterceptor cartAuthInterceptor) {
        this.cartAuthInterceptor = cartAuthInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(cartAuthInterceptor)
                .addPathPatterns("/v1/**");
    }
}
