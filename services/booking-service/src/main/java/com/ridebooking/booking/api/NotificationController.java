package com.ridebooking.booking.api;

import com.ridebooking.booking.api.dto.NotificationResponse;
import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.application.notifications.NotificationService;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** My inbox. Riders and drivers use the same endpoints and each only ever sees their own messages. */
@RestController
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /** Newest first, with how many are unread. */
    @GetMapping("/notifications")
    public NotificationResponse.Inbox inbox(@AuthenticationPrincipal Jwt jwt, @RequestParam(defaultValue = "20") int limit) {
        NotificationService.Inbox inbox = service.inbox(CurrentUser.from(jwt), limit);
        return new NotificationResponse.Inbox(inbox.unread(), inbox.items().stream().map(NotificationResponse::from).toList());
    }

    /** Cheap to poll: just the number for the bell. */
    @GetMapping("/notifications/unread-count")
    public Map<String, Long> unreadCount(@AuthenticationPrincipal Jwt jwt) {
        return Map.of("unread", service.unreadCount(CurrentUser.from(jwt)));
    }

    @PostMapping("/notifications/{id}/read")
    public ResponseEntity<Void> markRead(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        service.markRead(id, CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/notifications/read-all")
    public ResponseEntity<Void> markAllRead(@AuthenticationPrincipal Jwt jwt) {
        service.markAllRead(CurrentUser.from(jwt));
        return ResponseEntity.noContent().build();
    }
}
