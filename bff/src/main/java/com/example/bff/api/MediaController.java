package com.example.bff.api;

import com.example.bff.application.MediaFacade;
import com.example.bff.upstream.MediaClient;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.UUID;

@RestController
public class MediaController {

    private final MediaFacade mediaFacade;

    public MediaController(MediaFacade mediaFacade) {
        this.mediaFacade = mediaFacade;
    }

    @GetMapping("/api/media/{mediaId}/{variant}")
    public ResponseEntity<byte[]> variant(
            @PathVariable UUID mediaId,
            @PathVariable String variant
    ) {
        MediaClient.VariantContent content = mediaFacade.content(mediaId, variant);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .header(HttpHeaders.ETAG, content.etag())
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(content.content());
    }
}
