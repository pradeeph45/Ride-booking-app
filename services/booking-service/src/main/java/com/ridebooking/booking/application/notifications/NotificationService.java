package com.ridebooking.booking.application.notifications;

import com.ridebooking.booking.application.CurrentUser;
import com.ridebooking.booking.domain.Notification;
import com.ridebooking.booking.domain.NotificationNotFoundException;
import com.ridebooking.booking.domain.NotificationRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A person reads and clears their own inbox. Nobody can see or change anyone else's. */
@Service
public class NotificationService {

    static final int MAX_LIMIT = 50;

    private final NotificationRepository notifications;
    private final Clock clock;

    public NotificationService(NotificationRepository notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    public record Inbox(long unread, List<Notification> items) { }

    @Transactional(readOnly = true)
    public Inbox inbox(CurrentUser user, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_LIMIT));
        return new Inbox(notifications.countByUserIdAndReadAtIsNull(user.id()),
                notifications.findByUserIdOrderByCreatedAtDescIdDesc(user.id(), PageRequest.of(0, size)));
    }

    @Transactional(readOnly = true)
    public long unreadCount(CurrentUser user) {
        return notifications.countByUserIdAndReadAtIsNull(user.id());
    }

    /** Reading again is fine (nothing changes). Someone else's notification looks like it does not exist. */
    @Transactional
    public void markRead(UUID id, CurrentUser user) {
        if (!notifications.existsByIdAndUserId(id, user.id())) {
            throw new NotificationNotFoundException();
        }
        notifications.markRead(id, user.id(), clock.instant());
    }

    /** @return how many were unread before */
    @Transactional
    public int markAllRead(CurrentUser user) {
        return notifications.markAllRead(user.id(), clock.instant());
    }
}
