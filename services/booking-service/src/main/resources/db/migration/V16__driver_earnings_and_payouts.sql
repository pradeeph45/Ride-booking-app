-- Driver earnings and payouts.
--   bookings.completed_at : when the trip finished (earnings are counted by this date)
--   bookings.payout_id    : the payout that paid the driver for the trip; NULL until they cash out
--   driver_payouts        : one row per cash-out, with the amounts frozen at that moment
CREATE TABLE driver_payouts (
    id           BINARY(16)     NOT NULL PRIMARY KEY,
    driver_id    BINARY(16)     NOT NULL,
    trips        INT            NOT NULL,
    gross        DECIMAL(12, 2) NOT NULL,
    commission   DECIMAL(12, 2) NOT NULL,
    net          DECIMAL(12, 2) NOT NULL,
    currency     CHAR(3)        NOT NULL,
    status       VARCHAR(12)    NOT NULL,
    requested_at TIMESTAMP(6)   NOT NULL,
    paid_at      TIMESTAMP(6)   NULL,
    INDEX idx_payouts_driver (driver_id, requested_at)
);

ALTER TABLE bookings
    ADD COLUMN completed_at TIMESTAMP(6) NULL,
    ADD COLUMN payout_id    BINARY(16)   NULL,
    ADD CONSTRAINT fk_bookings_payout FOREIGN KEY (payout_id) REFERENCES driver_payouts (id),
    ADD INDEX idx_bookings_driver_earnings (driver_id, status, completed_at);

UPDATE bookings SET completed_at = updated_at WHERE status = 'COMPLETED' AND completed_at IS NULL;
