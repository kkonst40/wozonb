package com.example.seller.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class SellerWebConfiguration implements WebMvcConfigurer {

    private final SellerAuthInterceptor sellerAuthInterceptor;

    public SellerWebConfiguration(SellerAuthInterceptor sellerAuthInterceptor) {
        this.sellerAuthInterceptor = sellerAuthInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(sellerAuthInterceptor)
                .addPathPatterns("/v1/sellers", "/v1/sellers/**");
    }
}
