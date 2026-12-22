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
@RequestMapping("/api/me/avatar")
public class CustomerAvatarController {

    private final MediaFacade mediaFacade;

    public CustomerAvatarController(MediaFacade mediaFacade) {
        this.mediaFacade = mediaFacade;
    }

    @PostMapping
    public ResponseEntity<MediaImageDto> upload(
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt
    ) {
        MediaImageDto image = mediaFacade.upload(
                MediaFacade.ENTITY_CUSTOMER,
                UUID.fromString(jwt.getSubject()),
                file
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(image);
    }

    @DeleteMapping
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Jwt jwt) {
        mediaFacade.deleteEntity(MediaFacade.ENTITY_CUSTOMER, UUID.fromString(jwt.getSubject()));
        return ResponseEntity.noContent().build();
    }
}
