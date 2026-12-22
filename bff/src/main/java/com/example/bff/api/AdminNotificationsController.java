package com.example.bff.api;

import com.example.bff.application.NotificationFacade;
import com.example.bff.security.SessionService;
import com.example.bff.upstream.dto.NotificationDto;
import com.example.bff.upstream.dto.NotificationPageDto;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/admin/notifications")
@Validated
public class AdminNotificationsController {

    private final NotificationFacade notificationFacade;
    private final SessionService sessionService;

    public AdminNotificationsController(
            NotificationFacade notificationFacade,
            SessionService sessionService
    ) {
        this.notificationFacade = notificationFacade;
        this.sessionService = sessionService;
    }

    @GetMapping
    public NotificationPageDto list(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID orderId,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Boolean unread,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return notificationFacade.listForAdmin(
                customerId,
                orderId,
                type,
                status,
                unread,
                page,
                size
        );
    }

    @GetMapping("/{notificationId}")
    public NotificationDto get(
            @PathVariable UUID notificationId,
            @CookieValue(value = SessionService.ADMIN_COOKIE, required = false)
            String adminCookie
    ) {
        sessionService.requireAdmin(adminCookie);
        return notificationFacade.getForAdmin(notificationId);
    }
}
