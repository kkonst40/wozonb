package com.example.customer.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class CustomerMetrics {

    private final Counter created;
    private final Counter updated;
    private final Counter lookupsFound;
    private final Counter lookupsNotFound;

    public CustomerMetrics(MeterRegistry meterRegistry) {
        this.created = Counter.builder("customers.created")
                .register(meterRegistry);
        this.updated = Counter.builder("customers.updated")
                .register(meterRegistry);
        this.lookupsFound = Counter.builder("customers.lookup")
                .tag("result", "found")
                .register(meterRegistry);
        this.lookupsNotFound = Counter.builder("customers.lookup")
                .tag("result", "not_found")
                .register(meterRegistry);
    }

    public void created() {
        created.increment();
    }

    public void updated() {
        updated.increment();
    }

    public void lookupFound() {
        lookupsFound.increment();
    }

    public void lookupNotFound() {
        lookupsNotFound.increment();
    }
}
