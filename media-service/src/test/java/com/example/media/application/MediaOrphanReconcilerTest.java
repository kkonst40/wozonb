package com.example.media.application;

import com.example.media.repository.MediaRepository;
import com.example.media.storage.MediaStorage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaOrphanReconcilerTest {

    private static final Instant NOW = Instant.parse("2026-12-23T12:00:00Z");

    private final Set<String> activeKeys = new HashSet<>();
    private final FakeStorage storage = new FakeStorage();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final MediaRepository repository = new MediaRepository(null) {
        @Override
        public Set<String> findActiveObjectKeys() {
            return Set.copyOf(activeKeys);
        }
    };
    private final MediaOrphanReconciler reconciler = new MediaOrphanReconciler(
            storage,
            repository,
            new MediaMetrics(registry),
            true,
            Duration.ofHours(1)
    );

    @Test
    void deletesOnlyOrphanedObjectsOlderThanGracePeriod() {
        activeKeys.add("product/1/active/thumb.png");
        storage.add("product/1/orphan-old/thumb.png", NOW.minus(Duration.ofHours(2)));
        storage.add("product/1/active/thumb.png", NOW.minus(Duration.ofHours(3)));
        storage.add("product/1/orphan-fresh/thumb.png", NOW.minus(Duration.ofMinutes(30)));
        storage.add("product/1/orphan-boundary/thumb.png", NOW.minus(Duration.ofHours(1)));

        int deleted = reconciler.reconcile(NOW);

        assertEquals(1, deleted);
        assertEquals(
                Set.of(
                        "product/1/active/thumb.png",
                        "product/1/orphan-fresh/thumb.png",
                        "product/1/orphan-boundary/thumb.png"
                ),
                storage.remainingKeys()
        );
        assertEquals(1.0, counterCount("media.orphans.deleted"));
        assertEquals(0.0, counterCount("media.orphans.delete.failures"));
    }

    @Test
    void continuesDeletingWhenOneObjectFails() {
        storage.add("product/1/orphan-broken/thumb.png", NOW.minus(Duration.ofHours(2)));
        storage.add("product/1/orphan-ok/thumb.png", NOW.minus(Duration.ofHours(2)));
        storage.failDeleteKeys.add("product/1/orphan-broken/thumb.png");

        int deleted = reconciler.reconcile(NOW);

        assertEquals(1, deleted);
        assertTrue(storage.remainingKeys().contains("product/1/orphan-broken/thumb.png"));
        assertFalse(storage.remainingKeys().contains("product/1/orphan-ok/thumb.png"));
        assertEquals(1.0, counterCount("media.orphans.deleted"));
        assertEquals(1.0, counterCount("media.orphans.delete.failures"));
    }

    @Test
    void skipsReconciliationWhenDisabled() {
        MediaOrphanReconciler disabled = new MediaOrphanReconciler(
                storage,
                repository,
                new MediaMetrics(registry),
                false,
                Duration.ofHours(1)
        );

        disabled.cleanupOrphans();

        assertEquals(0, storage.listCalls);
    }

    @Test
    void rejectsNegativeGracePeriod() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new MediaOrphanReconciler(
                        storage,
                        repository,
                        new MediaMetrics(registry),
                        true,
                        Duration.ofSeconds(-1)
                )
        );
    }

    private double counterCount(String name) {
        var counter = registry.find(name).counter();
        return counter == null ? 0.0 : counter.count();
    }

    private static final class FakeStorage implements MediaStorage {

        private final Map<String, StoredObject> objects = new HashMap<>();
        private final Set<String> failDeleteKeys = new HashSet<>();
        private int listCalls;

        private void add(String key, Instant lastModified) {
            objects.put(key, new StoredObject(key, lastModified));
        }

        private Set<String> remainingKeys() {
            return Set.copyOf(objects.keySet());
        }

        @Override
        public void ensureBucket() {
        }

        @Override
        public void put(String objectKey, byte[] content, String contentType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] get(String objectKey) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(String objectKey) {
            if (failDeleteKeys.contains(objectKey)) {
                throw new RuntimeException("storage unavailable");
            }
            objects.remove(objectKey);
        }

        @Override
        public List<StoredObject> listObjects() {
            listCalls++;
            return List.copyOf(objects.values());
        }
    }
}
