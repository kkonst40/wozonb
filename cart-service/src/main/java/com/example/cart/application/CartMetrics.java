package com.example.cart.application;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class CartMetrics {

    private final MeterRegistry meterRegistry;

    public CartMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void changed(String action) {
        meterRegistry.counter("carts.items.changed", "action", action).increment();
    }

    public void expired(int count) {
        if (count > 0) {
            meterRegistry.counter("carts.expired").increment(count);
        }
    }
}
