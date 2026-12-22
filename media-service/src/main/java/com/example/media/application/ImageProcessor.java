package com.example.media.application;

import com.example.media.config.MediaProperties;
import com.example.media.domain.MediaVariant;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

@Component
public class ImageProcessor {

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private final long maxImagePixels;

    public ImageProcessor(MediaProperties properties) {
        this.maxImagePixels = properties.maxImagePixels();
    }

    public ProcessedImage process(byte[] content) {
        if (content == null || content.length == 0) {
            throw new MediaErrors.InvalidImage("Image file is empty");
        }
        DetectedType detected = detect(content);
        BufferedImage decoded = decode(content, detected);
        int width = decoded.getWidth();
        int height = decoded.getHeight();
        if ((long) width * (long) height > maxImagePixels) {
            throw new MediaErrors.InvalidImage("Image dimensions are too large");
        }

        List<GeneratedVariant> variants = new ArrayList<>();
        String originalExtension = switch (detected) {
            case JPEG -> "jpg";
            case PNG -> "png";
            case WEBP -> "webp";
        };
        variants.add(new GeneratedVariant(
                MediaVariant.ORIGINAL,
                content,
                detected.contentType,
                sha256Hex(content),
                width,
                height,
                originalExtension
        ));

        boolean alpha = decoded.getColorModel().hasAlpha();
        String variantFormat = alpha || detected == DetectedType.PNG ? "png" : "jpg";
        String variantContentType = "png".equals(variantFormat) ? "image/png" : "image/jpeg";
        String variantExtension = "png".equals(variantFormat) ? "png" : "jpg";

        for (MediaVariant variant : List.of(MediaVariant.LARGE, MediaVariant.MEDIUM, MediaVariant.THUMB)) {
            BufferedImage scaled = scale(decoded, variant.maxDimension(), alpha);
            byte[] encoded = encode(scaled, variantFormat);
            variants.add(new GeneratedVariant(
                    variant,
                    encoded,
                    variantContentType,
                    sha256Hex(encoded),
                    scaled.getWidth(),
                    scaled.getHeight(),
                    variantExtension
            ));
        }
        return new ProcessedImage(detected.contentType, width, height, sha256Hex(content), variants);
    }

    public static String sha256Hex(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private DetectedType detect(byte[] content) {
        if (content.length >= 3
                && (content[0] & 0xFF) == 0xFF
                && (content[1] & 0xFF) == 0xD8
                && (content[2] & 0xFF) == 0xFF) {
            return DetectedType.JPEG;
        }
        if (content.length >= PNG_SIGNATURE.length) {
            boolean png = true;
            for (int index = 0; index < PNG_SIGNATURE.length; index++) {
                if (content[index] != PNG_SIGNATURE[index]) {
                    png = false;
                    break;
                }
            }
            if (png) {
                return DetectedType.PNG;
            }
        }
        if (content.length >= 12
                && content[0] == 'R' && content[1] == 'I' && content[2] == 'F' && content[3] == 'F'
                && content[8] == 'W' && content[9] == 'E' && content[10] == 'B' && content[11] == 'P') {
            return DetectedType.WEBP;
        }
        throw new MediaErrors.UnsupportedType("Only JPEG, PNG and WebP images are supported");
    }

    private BufferedImage decode(byte[] content, DetectedType type) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) {
                throw new MediaErrors.InvalidImage("Could not read image");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new MediaErrors.InvalidImage("Could not decode image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    throw new MediaErrors.InvalidImage("Image has invalid dimensions");
                }
                if ((long) width * (long) height > maxImagePixels) {
                    throw new MediaErrors.InvalidImage("Image dimensions are too large");
                }
                BufferedImage image = reader.read(0);
                if (image == null) {
                    throw new MediaErrors.InvalidImage("Could not decode " + type.name().toLowerCase(Locale.ROOT));
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (MediaErrors.InvalidImage | MediaErrors.UnsupportedType exception) {
            throw exception;
        } catch (Exception exception) {
            throw new MediaErrors.InvalidImage("Invalid or corrupted image");
        }
    }

    private BufferedImage scale(BufferedImage source, int maxDimension, boolean alpha) {
        int width = source.getWidth();
        int height = source.getHeight();
        int longest = Math.max(width, height);
        double ratio = Math.min(1.0, (double) maxDimension / (double) longest);
        int targetWidth = Math.max(1, (int) Math.round(width * ratio));
        int targetHeight = Math.max(1, (int) Math.round(height * ratio));
        if (targetWidth == width && targetHeight == height) {
            return source;
        }
        BufferedImage target = new BufferedImage(
                targetWidth,
                targetHeight,
                alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB
        );
        Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (!alpha) {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, targetWidth, targetHeight);
            }
            graphics.drawImage(source, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    private byte[] encode(BufferedImage image, String format) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if ("jpg".equals(format)) {
                ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
                ImageWriteParam params = writer.getDefaultWriteParam();
                if (params.canWriteCompressed()) {
                    params.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    params.setCompressionQuality(0.85f);
                }
                try (ImageOutputStream imageOutput = ImageIO.createImageOutputStream(output)) {
                    writer.setOutput(imageOutput);
                    writer.write(null, new IIOImage(toRgb(image), null, null), params);
                } finally {
                    writer.dispose();
                }
            } else {
                BufferedImage pngSource = image.getColorModel().hasAlpha() ? image : toRgb(image);
                if (!ImageIO.write(pngSource, "png", output)) {
                    throw new MediaErrors.InvalidImage("Could not encode image variant");
                }
            }
            return output.toByteArray();
        } catch (MediaErrors.InvalidImage exception) {
            throw exception;
        } catch (Exception exception) {
            throw new MediaErrors.InvalidImage("Could not encode image variant");
        }
    }

    private BufferedImage toRgb(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_INT_RGB) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
            graphics.drawImage(image, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return rgb;
    }

    private enum DetectedType {
        JPEG("image/jpeg"),
        PNG("image/png"),
        WEBP("image/webp");

        private final String contentType;

        DetectedType(String contentType) {
            this.contentType = contentType;
        }
    }

    public record GeneratedVariant(
            MediaVariant variant,
            byte[] content,
            String contentType,
            String checksum,
            int width,
            int height,
            String extension
    ) {
    }

    public record ProcessedImage(
            String contentType,
            int width,
            int height,
            String checksum,
            List<GeneratedVariant> variants
    ) {
    }
}
