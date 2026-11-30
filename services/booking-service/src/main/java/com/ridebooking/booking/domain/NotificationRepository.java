package com.ridebooking.booking.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByUserIdOrderByCreatedAtDescIdDesc(UUID userId, Pageable page);

    long countByUserIdAndReadAtIsNull(UUID userId);

    long countByEventId(UUID eventId);

    /** Marks one of MY notifications read. 0 means it is not mine (or does not exist); already read stays as it was. */
    @Modifying
    @Query("update Notification n set n.readAt = :now where n.id = :id and n.userId = :user and n.readAt is null")
    int markRead(@Param("id") UUID id, @Param("user") UUID user, @Param("now") Instant now);

    boolean existsByIdAndUserId(UUID id, UUID userId);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.userId = :user and n.readAt is null")
    int markAllRead(@Param("user") UUID user, @Param("now") Instant now);
}
