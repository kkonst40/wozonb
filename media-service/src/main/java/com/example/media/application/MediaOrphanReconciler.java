package com.example.media.application;

import com.example.media.repository.MediaRepository;
import com.example.media.storage.MediaStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;

@Component
public class MediaOrphanReconciler {

    private static final Logger logger = LoggerFactory.getLogger(MediaOrphanReconciler.class);

    private final MediaStorage storage;
    private final MediaRepository repository;
    private final MediaMetrics metrics;
    private final boolean enabled;
    private final Duration gracePeriod;

    public MediaOrphanReconciler(
            MediaStorage storage,
            MediaRepository repository,
            MediaMetrics metrics,
            @Value("${app.media.orphan-cleanup-enabled:true}") boolean enabled,
            @Value("${app.media.orphan-cleanup-grace-period:1h}") Duration gracePeriod
    ) {
        if (gracePeriod == null || gracePeriod.isNegative()) {
            throw new IllegalArgumentException("Media orphan cleanup grace period must not be negative");
        }
        this.storage = storage;
        this.repository = repository;
        this.metrics = metrics;
        this.enabled = enabled;
        this.gracePeriod = gracePeriod;
    }

    @Scheduled(
            fixedDelayString = "${app.media.orphan-cleanup-interval:1h}",
            initialDelayString = "${app.media.orphan-cleanup-initial-delay:1m}"
    )
    public void cleanupOrphans() {
        if (!enabled) {
            return;
        }
        try {
            int deleted = reconcile(Instant.now());
            if (deleted > 0) {
                logger.info("Deleted {} orphaned media objects", deleted);
            }
        } catch (RuntimeException exception) {
            logger.warn("Could not reconcile orphaned media objects", exception);
        }
    }

    int reconcile(Instant now) {
        Set<String> activeKeys = repository.findActiveObjectKeys();
        Instant cutoff = now.minus(gracePeriod);
        int deleted = 0;
        for (MediaStorage.StoredObject object : storage.listObjects()) {
            if (object.lastModified() == null
                    || !object.lastModified().isBefore(cutoff)
                    || activeKeys.contains(object.key())) {
                continue;
            }
            try {
                storage.delete(object.key());
                metrics.orphanDeleted();
                deleted++;
            } catch (RuntimeException exception) {
                metrics.orphanDeleteFailure();
                logger.warn(
                        "Could not delete orphaned media object {}: {}",
                        object.key(),
                        exception.getMessage()
                );
            }
        }
        return deleted;
    }
}
