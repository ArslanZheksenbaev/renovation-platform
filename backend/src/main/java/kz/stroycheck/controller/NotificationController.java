package kz.stroycheck.controller;

import jakarta.validation.Valid;
import java.util.Map;
import java.util.UUID;
import kz.stroycheck.dto.NotificationDto;
import kz.stroycheck.dto.PageResponse;
import kz.stroycheck.dto.PushSubscriptionRequest;
import kz.stroycheck.mapper.NotificationMapper;
import kz.stroycheck.security.SecurityUtils;
import kz.stroycheck.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final NotificationMapper notificationMapper;
    private final SecurityUtils securityUtils;

    @GetMapping
    public ResponseEntity<PageResponse<NotificationDto>> getNotifications(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        Page<NotificationDto> notifications = notificationService
                .getNotifications(securityUtils.getCurrentUserId(), page, size)
                .map(notificationMapper::toDto);
        return ResponseEntity.ok(new PageResponse<>(
                notifications.getContent(),
                notifications.getTotalElements(),
                notifications.getNumber(),
                notifications.getSize()));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> getUnreadCount() {
        long count = notificationService.getUnreadCount(securityUtils.getCurrentUserId());
        return ResponseEntity.ok(Map.of("unreadCount", count));
    }

    @PutMapping("/{id}/read")
    public ResponseEntity<Void> markRead(@PathVariable UUID id) {
        notificationService.markRead(id, securityUtils.getCurrentUserId());
        return ResponseEntity.ok().build();
    }

    @PutMapping("/read-all")
    public ResponseEntity<Void> markAllRead() {
        notificationService.markAllRead(securityUtils.getCurrentUserId());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/push-subscription")
    public ResponseEntity<Void> subscribePush(@Valid @RequestBody PushSubscriptionRequest request) {
        notificationService.subscribePush(
                securityUtils.getCurrentUserId(), request.endpoint(), request.p256dh(), request.auth());
        return ResponseEntity.ok().build();
    }

    @DeleteMapping("/push-subscription")
    public ResponseEntity<Void> unsubscribePush(@RequestParam String endpoint) {
        notificationService.unsubscribePush(endpoint, securityUtils.getCurrentUserId());
        return ResponseEntity.ok().build();
    }
}
