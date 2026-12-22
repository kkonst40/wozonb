package com.example.bff.api;

import com.example.bff.application.MediaFacade;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.CustomerClient;
import com.example.bff.upstream.dto.CustomerDto;
import com.example.bff.upstream.dto.CustomerPageDto;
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
@RequestMapping("/api/admin/customers")
@Validated
public class AdminCustomersController {

    private final CustomerClient customerClient;
    private final SessionService sessionService;
    private final MediaFacade mediaFacade;

    public AdminCustomersController(
            CustomerClient customerClient,
            SessionService sessionService,
            MediaFacade mediaFacade
    ) {
        this.customerClient = customerClient;
        this.sessionService = sessionService;
        this.mediaFacade = mediaFacade;
    }

    @GetMapping
    public CustomerPageDto list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(customerClient.list(page, size));
    }

    @PostMapping
    public ResponseEntity<CustomerDto> create(
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaFacade.enrich(customerClient.create(body)));
    }

    @PutMapping("/{customerId}")
    public CustomerDto update(
            @PathVariable UUID customerId,
            @RequestBody JsonNode body,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return mediaFacade.enrich(customerClient.update(customerId, body));
    }
}
