package com.example.media.application;

import com.example.media.TestcontainersConfiguration;
import com.example.media.domain.MediaAsset;
import com.example.media.domain.MediaEntityType;
import com.example.media.storage.MediaStorage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class MediaOrphanReconcilerIntegrationTest {

    @Autowired
    private MediaService mediaService;

    @Autowired
    private MediaOrphanReconciler reconciler;

    @Autowired
    private MediaStorage storage;

    @DynamicPropertySource
    static void minioProperties(DynamicPropertyRegistry registry) {
        TestcontainersConfiguration.registerMinio(registry);
    }

    @Test
    void deletesOldOrphanObjectsAndKeepsActiveOnes() throws Exception {
        UUID productId = UUID.randomUUID();
        byte[] png = pngBytes();
        MediaAsset active = mediaService.upload(MediaEntityType.PRODUCT, productId, "active.png", png);
        List<String> activeKeys = active.variants().stream()
                .map(MediaAsset.StoredVariant::objectKey)
                .toList();
        String orphanKey = "product/" + UUID.randomUUID() + "/" + UUID.randomUUID() + "/thumb.png";
        storage.put(orphanKey, png, "image/png");

        try {
            int deleted = reconciler.reconcile(Instant.now().plus(Duration.ofHours(2)));

            assertTrue(deleted >= 1);
            Set<String> remaining = storage.listObjects().stream()
                    .map(MediaStorage.StoredObject::key)
                    .collect(Collectors.toSet());
            assertFalse(remaining.contains(orphanKey));
            for (String key : activeKeys) {
                assertTrue(remaining.contains(key));
            }
        } finally {
            mediaService.delete(active.id(), MediaEntityType.PRODUCT, productId);
        }
    }

    private static byte[] pngBytes() throws Exception {
        BufferedImage image = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
