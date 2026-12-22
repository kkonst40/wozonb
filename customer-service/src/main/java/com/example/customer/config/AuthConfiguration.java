package com.example.customer.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration
public class AuthConfiguration {

    @Bean
    public PasswordEncoder passwordEncoder(
            @Value("${app.auth.bcrypt-strength:12}") int bcryptStrength
    ) {
        return new BCryptPasswordEncoder(bcryptStrength);
    }
}
