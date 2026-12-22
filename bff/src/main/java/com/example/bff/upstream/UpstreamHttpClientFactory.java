package com.example.bff.upstream;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

@Component
public class UpstreamHttpClientFactory {

    private final JsonMapper jsonMapper;
    private final MeterRegistry meterRegistry;
    private final Duration connectTimeout;
    private final Duration requestTimeout;

    public UpstreamHttpClientFactory(
            JsonMapper jsonMapper,
            MeterRegistry meterRegistry,
            @Value("${app.upstream.connect-timeout:2s}") Duration connectTimeout,
            @Value("${app.upstream.request-timeout:5s}") Duration requestTimeout
    ) {
        this.jsonMapper = jsonMapper;
        this.meterRegistry = meterRegistry;
        this.connectTimeout = connectTimeout;
        this.requestTimeout = requestTimeout;
    }

    public UpstreamHttpClient create(String upstream, String baseUrl) {
        return new UpstreamHttpClient(
                jsonMapper,
                meterRegistry,
                upstream,
                baseUrl,
                connectTimeout,
                requestTimeout
        );
    }
}
