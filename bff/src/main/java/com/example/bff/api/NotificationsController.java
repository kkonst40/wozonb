package com.example.bff.api;

import com.example.bff.api.dto.CustomerNotificationPageResponse;
import com.example.bff.api.dto.CustomerNotificationResponse;
import com.example.bff.application.NotificationFacade;
import com.example.bff.upstream.dto.ReadAllResponseDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
@Validated
public class NotificationsController {

    private final NotificationFacade notificationFacade;

    public NotificationsController(NotificationFacade notificationFacade) {
        this.notificationFacade = notificationFacade;
    }

    @GetMapping
    public CustomerNotificationPageResponse list(
            @RequestParam(required = false) UUID orderId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean unread,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return notificationFacade.listForCustomer(
                customerId(jwt),
                orderId,
                type,
                status,
                unread,
                page,
                size
        );
    }

    @GetMapping("/{notificationId}")
    public CustomerNotificationResponse get(
            @PathVariable UUID notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return notificationFacade.getForCustomer(customerId(jwt), notificationId);
    }

    @PostMapping("/{notificationId}/read")
    public CustomerNotificationResponse markRead(
            @PathVariable UUID notificationId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return notificationFacade.markReadForCustomer(customerId(jwt), notificationId);
    }

    @PostMapping("/read-all")
    public ReadAllResponseDto markAllRead(@AuthenticationPrincipal Jwt jwt) {
        return notificationFacade.markAllReadForCustomer(customerId(jwt));
    }

    private UUID customerId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
