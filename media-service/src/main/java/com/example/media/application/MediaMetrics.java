package com.example.media.application;

import com.example.media.domain.MediaEntityType;
import com.example.media.domain.MediaVariant;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component
public class MediaMetrics {

    private final MeterRegistry meterRegistry;

    public MediaMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void upload(MediaEntityType entityType, String result) {
        meterRegistry.counter(
                "media.uploads",
                "entity", entityType.name().toLowerCase(Locale.ROOT),
                "result", result
        ).increment();
    }

    public void variantGenerated(MediaVariant variant) {
        meterRegistry.counter(
                "media.variants.generated",
                "variant", variant.name().toLowerCase(Locale.ROOT)
        ).increment();
    }

    public void delete(MediaEntityType entityType) {
        meterRegistry.counter(
                "media.deletes",
                "entity", entityType.name().toLowerCase(Locale.ROOT)
        ).increment();
    }

    public void orphanDeleted() {
        meterRegistry.counter("media.orphans.deleted").increment();
    }

    public void orphanDeleteFailure() {
        meterRegistry.counter("media.orphans.delete.failures").increment();
    }
}
