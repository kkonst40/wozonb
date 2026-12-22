package com.example.media.api;

import com.example.media.api.dto.MediaAssetResponse;
import com.example.media.api.dto.ReorderMediaRequest;
import com.example.media.application.MediaErrors;
import com.example.media.application.MediaService;
import com.example.media.domain.MediaAsset;
import com.example.media.domain.MediaEntityType;
import com.example.media.domain.MediaVariant;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/internal/media")
public class InternalMediaController {

    private final MediaService mediaService;

    public InternalMediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MediaAssetResponse> upload(
            @RequestParam MediaEntityType entityType,
            @RequestParam UUID entityId,
            @RequestPart("file") MultipartFile file
    ) {
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException exception) {
            throw new MediaErrors.InvalidRequest("Could not read uploaded file");
        }
        MediaAsset asset = mediaService.upload(
                entityType,
                entityId,
                file.getOriginalFilename(),
                content
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(MediaAssetResponse.from(asset));
    }

    @GetMapping
    public List<MediaAssetResponse> list(
            @RequestParam MediaEntityType entityType,
            @RequestParam List<UUID> entityIds
    ) {
        return mediaService.listByEntities(entityType, entityIds).stream()
                .map(MediaAssetResponse::from)
                .toList();
    }

    @GetMapping("/entity/{entityType}/{entityId}")
    public List<MediaAssetResponse> listEntity(
            @PathVariable MediaEntityType entityType,
            @PathVariable UUID entityId
    ) {
        return mediaService.listByEntity(entityType, entityId).stream()
                .map(MediaAssetResponse::from)
                .toList();
    }

    @PutMapping("/order")
    public List<MediaAssetResponse> reorder(@RequestBody ReorderMediaRequest request) {
        if (request == null) {
            throw new MediaErrors.InvalidRequest("Request body is required");
        }
        return mediaService.reorder(
                        request.entityType(),
                        request.entityId(),
                        request.mediaIds()
                ).stream()
                .map(MediaAssetResponse::from)
                .toList();
    }

    @DeleteMapping("/{mediaId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID mediaId,
            @RequestParam(required = false) MediaEntityType entityType,
            @RequestParam(required = false) UUID entityId
    ) {
        mediaService.delete(mediaId, entityType, entityId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/entity/{entityType}/{entityId}")
    public ResponseEntity<Void> deleteEntity(
            @PathVariable MediaEntityType entityType,
            @PathVariable UUID entityId
    ) {
        mediaService.deleteEntity(entityType, entityId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{mediaId}/variants/{variant}")
    public ResponseEntity<byte[]> variant(
            @PathVariable UUID mediaId,
            @PathVariable String variant
    ) {
        MediaVariant parsed = MediaVariant.parse(variant);
        if (parsed == null) {
            throw new MediaErrors.InvalidRequest("Unknown media variant: " + variant);
        }
        MediaService.VariantContent content = mediaService.getVariant(mediaId, parsed);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .header(HttpHeaders.ETAG, "\"" + content.checksum() + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "public, max-age=31536000, immutable")
                .header("X-Content-Type-Options", "nosniff")
                .body(content.content());
    }
}
