package com.example.media.application;

import com.example.media.config.MediaProperties;
import com.example.media.domain.MediaVariant;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor(new MediaProperties(
            "local-dev-token",
            5 * 1024 * 1024,
            40_000_000L,
            10,
            10,
            new MediaProperties.Minio("http://localhost:9000", "minio", "miniosecret", "media")
    ));

    @Test
    void generatesScaledPngVariantsWithoutUpscaling() throws Exception {
        byte[] png = imageBytes(1200, 600, "png", true);
        ImageProcessor.ProcessedImage processed = processor.process(png);

        assertEquals("image/png", processed.contentType());
        assertEquals(1200, processed.width());
        assertEquals(600, processed.height());
        Map<MediaVariant, ImageProcessor.GeneratedVariant> variants = processed.variants().stream()
                .collect(Collectors.toMap(ImageProcessor.GeneratedVariant::variant, Function.identity()));
        assertEquals(1200, variants.get(MediaVariant.ORIGINAL).width());
        assertEquals(1200, variants.get(MediaVariant.LARGE).width());
        assertEquals(800, variants.get(MediaVariant.MEDIUM).width());
        assertEquals(400, variants.get(MediaVariant.MEDIUM).height());
        assertEquals(256, variants.get(MediaVariant.THUMB).width());
        assertEquals(128, variants.get(MediaVariant.THUMB).height());
        assertEquals("image/png", variants.get(MediaVariant.THUMB).contentType());
        assertTrue(variants.get(MediaVariant.THUMB).content().length > 0);
        assertEquals(png.length, variants.get(MediaVariant.ORIGINAL).content().length);
    }

    @Test
    void encodesJpegVariantsAsJpeg() throws Exception {
        byte[] jpeg = imageBytes(300, 200, "jpg", false);
        ImageProcessor.ProcessedImage processed = processor.process(jpeg);

        assertEquals("image/jpeg", processed.contentType());
        MediaVariantView view = variants(processed);
        assertEquals(300, view.large().width());
        assertEquals(256, view.thumb().width());
        assertEquals("image/jpeg", view.thumb().contentType());
        assertEquals(ImageProcessor.sha256Hex(view.thumb().content()), view.thumb().checksum());
    }

    @Test
    void rejectsUnknownFormatsAndCorruptedImages() throws Exception {
        assertThrows(MediaErrors.UnsupportedType.class, () -> processor.process("not an image".getBytes()));
        byte[] corruptedPng = new byte[]{
                (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x01, 0x02, 0x03
        };
        assertThrows(MediaErrors.InvalidImage.class, () -> processor.process(corruptedPng));
    }

    private MediaVariantView variants(ImageProcessor.ProcessedImage processed) {
        Map<MediaVariant, ImageProcessor.GeneratedVariant> map = processed.variants().stream()
                .collect(Collectors.toMap(ImageProcessor.GeneratedVariant::variant, Function.identity()));
        return new MediaVariantView(map.get(MediaVariant.LARGE), map.get(MediaVariant.THUMB));
    }

    private record MediaVariantView(
            ImageProcessor.GeneratedVariant large,
            ImageProcessor.GeneratedVariant thumb
    ) {
    }

    private byte[] imageBytes(int width, int height, String format, boolean alpha) throws Exception {
        BufferedImage image = new BufferedImage(
                width,
                height,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(alpha ? new Color(20, 120, 220, 160) : new Color(20, 120, 220));
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(Color.WHITE);
            graphics.fillRect(width / 4, height / 4, width / 2, height / 2);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, format, output);
        return output.toByteArray();
    }
}
