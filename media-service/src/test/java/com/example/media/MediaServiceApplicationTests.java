package com.example.media;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MediaServiceApplicationTests {

    @DynamicPropertySource
    static void minioProperties(DynamicPropertyRegistry registry) {
        TestcontainersConfiguration.registerMinio(registry);
    }

    @Test
    void contextLoads() {
    }
}
