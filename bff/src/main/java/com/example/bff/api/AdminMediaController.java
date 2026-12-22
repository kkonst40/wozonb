package com.example.bff.api;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.api.dto.MediaOrderRequest;
import com.example.bff.application.BffValidationException;
import com.example.bff.application.MediaFacade;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin")
public class AdminMediaController {

    private final MediaFacade mediaFacade;

    public AdminMediaController(MediaFacade mediaFacade) {
        this.mediaFacade = mediaFacade;
    }

    @GetMapping("/banners")
    public List<MediaImageDto> banners() {
        return mediaFacade.bannersStrict();
    }

    @PostMapping("/banners")
    public ResponseEntity<MediaImageDto> uploadBanner(@RequestPart("file") MultipartFile file) {
        MediaImageDto image = mediaFacade.upload(
                MediaFacade.ENTITY_SITE_BANNER,
                mediaFacade.siteEntityId(),
                file
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(image);
    }

    @PutMapping("/banners/order")
    public List<MediaImageDto> reorderBanners(@RequestBody MediaOrderRequest request) {
        if (request == null || request.mediaIds() == null) {
            throw new BffValidationException("mediaIds is required");
        }
        return mediaFacade.reorder(
                MediaFacade.ENTITY_SITE_BANNER,
                mediaFacade.siteEntityId(),
                request.mediaIds()
        );
    }

    @DeleteMapping("/banners/{mediaId}")
    public ResponseEntity<Void> deleteBanner(@PathVariable UUID mediaId) {
        mediaFacade.delete(mediaId, MediaFacade.ENTITY_SITE_BANNER, mediaFacade.siteEntityId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/customers/{customerId}/avatar")
    public List<MediaImageDto> customerAvatar(@PathVariable UUID customerId) {
        return mediaFacade.listForEntity(MediaFacade.ENTITY_CUSTOMER, customerId);
    }

    @PostMapping("/customers/{customerId}/avatar")
    public ResponseEntity<MediaImageDto> uploadCustomerAvatar(
            @PathVariable UUID customerId,
            @RequestPart("file") MultipartFile file
    ) {
        MediaImageDto image = mediaFacade.upload(MediaFacade.ENTITY_CUSTOMER, customerId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(image);
    }

    @DeleteMapping("/customers/{customerId}/avatar")
    public ResponseEntity<Void> deleteCustomerAvatar(@PathVariable UUID customerId) {
        mediaFacade.deleteEntity(MediaFacade.ENTITY_CUSTOMER, customerId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sellers/{sellerId}/logo")
    public List<MediaImageDto> sellerLogo(@PathVariable UUID sellerId) {
        return mediaFacade.listForEntity(MediaFacade.ENTITY_SELLER, sellerId);
    }

    @PostMapping("/sellers/{sellerId}/logo")
    public ResponseEntity<MediaImageDto> uploadSellerLogo(
            @PathVariable UUID sellerId,
            @RequestPart("file") MultipartFile file
    ) {
        MediaImageDto image = mediaFacade.upload(MediaFacade.ENTITY_SELLER, sellerId, file);
        return ResponseEntity.status(HttpStatus.CREATED).body(image);
    }

    @DeleteMapping("/sellers/{sellerId}/logo")
    public ResponseEntity<Void> deleteSellerLogo(@PathVariable UUID sellerId) {
        mediaFacade.deleteEntity(MediaFacade.ENTITY_SELLER, sellerId);
        return ResponseEntity.noContent().build();
    }
}
