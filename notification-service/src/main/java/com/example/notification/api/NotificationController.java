package com.example.notification.api;

import com.example.notification.api.dto.NotificationPageResponse;
import com.example.notification.api.dto.NotificationResponse;
import com.example.notification.api.dto.ReadAllNotificationsResponse;
import com.example.notification.application.NotificationPage;
import com.example.notification.application.NotificationQueryService;
import com.example.notification.domain.NotificationStatus;
import com.example.notification.domain.NotificationType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
public class NotificationController {

    private final NotificationQueryService notificationQueryService;
    private final NotificationMapper notificationMapper;

    public NotificationController(
            NotificationQueryService notificationQueryService,
            NotificationMapper notificationMapper
    ) {
        this.notificationQueryService = notificationQueryService;
        this.notificationMapper = notificationMapper;
    }

    @GetMapping
    public NotificationPageResponse list(
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID orderId,
            @RequestParam(required = false) NotificationType type,
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(required = false) Boolean unread,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        NotificationPage result = notificationQueryService.list(
                customerId,
                orderId,
                type,
                status,
                unread,
                page,
                size
        );
        return new NotificationPageResponse(
                result.items().stream().map(notificationMapper::toResponse).toList(),
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }

    @GetMapping("/{notificationId}")
    public NotificationResponse get(@PathVariable UUID notificationId) {
        return notificationMapper.toResponse(notificationQueryService.findById(notificationId));
    }

    @PostMapping("/{notificationId}/read")
    public NotificationResponse markRead(
            @PathVariable UUID notificationId,
            @RequestParam UUID customerId
    ) {
        return notificationMapper.toResponse(
                notificationQueryService.markRead(notificationId, customerId)
        );
    }

    @PostMapping("/read-all")
    public ReadAllNotificationsResponse markAllRead(@RequestParam UUID customerId) {
        return new ReadAllNotificationsResponse(
                Math.toIntExact(notificationQueryService.markAllRead(customerId))
        );
    }
}
