-- Notifications. Two halves:
--   outbox_events : written in the SAME transaction as the change it announces; a relay publishes it to Kafka.
--   notifications : what each person sees in the app, built by the Kafka consumer from those events.

CREATE TABLE outbox_events (
    id           BINARY(16)   NOT NULL,   -- also the event id carried in the message
    topic        VARCHAR(100) NOT NULL,
    event_key    VARCHAR(100) NOT NULL,   -- the booking id: events of one trip stay in order within a partition
    payload      TEXT         NOT NULL,   -- JSON: ids and amounts only, no names, addresses or contact details
    created_at   TIMESTAMP(6) NOT NULL,
    published_at TIMESTAMP(6) NULL,       -- NULL until Kafka has acknowledged it
    attempts     INT          NOT NULL,
    last_error   VARCHAR(200) NULL,
    PRIMARY KEY (id),
    INDEX idx_outbox_pending (published_at, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE notifications (
    id         BINARY(16)   NOT NULL,
    user_id    BINARY(16)   NOT NULL,     -- auth-service user id; no FK across services
    event_id   BINARY(16)   NOT NULL,
    audience   VARCHAR(10)  NOT NULL,     -- RIDER or DRIVER: which side of the app it belongs to
    type       VARCHAR(30)  NOT NULL,
    title      VARCHAR(100) NOT NULL,
    body       VARCHAR(300) NOT NULL,
    booking_id BINARY(16)   NULL,
    created_at TIMESTAMP(6) NOT NULL,
    read_at    TIMESTAMP(6) NULL,
    PRIMARY KEY (id),
    -- the guard against Kafka delivering the same event twice: one notification per event per person
    CONSTRAINT uk_notification_event_user UNIQUE (event_id, user_id),
    INDEX idx_notification_user (user_id, created_at),
    INDEX idx_notification_unread (user_id, read_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
