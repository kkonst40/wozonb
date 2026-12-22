package com.example.media;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.grafana.LgtmStackContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.containers.wait.strategy.Wait;

import java.time.Duration;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    private static final LgtmStackContainer GRAFANA_LGTM =
            new LgtmStackContainer(DockerImageName.parse("grafana/otel-lgtm:0.41.2"));
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18"));
    private static final GenericContainer<?> MINIO =
            new GenericContainer<>(DockerImageName.parse("bitnamilegacy/minio:2025.7.23-debian-12-r5"))
                    .withEnv("MINIO_ROOT_USER", "minio")
                    .withEnv("MINIO_ROOT_PASSWORD", "miniosecret")
                    .withExposedPorts(9000)
                    .waitingFor(Wait.forHttp("/minio/health/live")
                            .forPort(9000)
                            .withStartupTimeout(Duration.ofSeconds(60)));

    @Bean
    @ServiceConnection
    LgtmStackContainer grafanaLgtmContainer() {
        return GRAFANA_LGTM;
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return POSTGRES;
    }

    @DynamicPropertySource
    static void minioProperties(DynamicPropertyRegistry registry) {
        registerMinio(registry);
    }

    public static void registerMinio(DynamicPropertyRegistry registry) {
        if (!MINIO.isRunning()) {
            MINIO.start();
        }
        registry.add("app.media.minio.endpoint",
                () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
    }
}
