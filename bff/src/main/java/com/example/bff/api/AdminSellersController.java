package com.example.bff.api;

import com.example.bff.application.MediaFacade;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.SellerClient;
import com.example.bff.upstream.dto.SellerDto;
import com.example.bff.upstream.dto.SellerPageDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/sellers")
@Validated
public class AdminSellersController {

    private final SellerClient sellerClient;
    private final SessionService sessionService;
    private final MediaFacade mediaFacade;

    public AdminSellersController(
            SellerClient sellerClient,
            SessionService sessionService,
            MediaFacade mediaFacade
    ) {
        this.sellerClient = sellerClient;
        this.sessionService = sessionService;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public SellerPageDto list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(sellerClient.list(page, size));
    }

    @GetMapping("/{sellerId}")
    public SellerDto get(
            @PathVariable UUID sellerId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(sellerClient.getById(sellerId));
    }

    @PostMapping
    public ResponseEntity<SellerDto> create(
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaFacade.enrich(sellerClient.create(body)));
    }

    @PutMapping("/{sellerId}")
    public SellerDto update(
            @PathVariable UUID sellerId,
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(sellerClient.update(sellerId, body));
    }
}
