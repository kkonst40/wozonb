package com.example.bff.api;

import com.example.bff.api.dto.MediaImageDto;
import com.example.bff.application.MediaFacade;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/seller/me/logo")
public class SellerLogoController {

    private final MediaFacade mediaFacade;

    public SellerLogoController(MediaFacade mediaFacade) {
        this.mediaFacade = mediaFacade;
    }

    @PostMapping
    public ResponseEntity<MediaImageDto> upload(
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt
    ) {
        MediaImageDto logo = mediaFacade.upload(
                MediaFacade.ENTITY_SELLER,
                UUID.fromString(jwt.getSubject()),
                file
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(logo);
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt) {
        mediaFacade.deleteEntity(MediaFacade.ENTITY_SELLER, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }
}
