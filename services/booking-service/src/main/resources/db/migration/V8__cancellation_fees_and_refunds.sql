-- Cancellation fees and refunds.
--   bookings.matched_at        : when a driver was assigned; the fee grace period counts from here
--   bookings.cancellation_fee  : what the rider owes for cancelling (NULL = no fee)
--   payments.kind              : what the charge is for (the trip fare, or a cancellation fee)
--   payments.refunded_amount   : money returned or reserved for return; never above the amount charged
--   refunds                    : one row per refund, the audit trail and the idempotency guard

ALTER TABLE bookings
    ADD COLUMN matched_at       TIMESTAMP(6)   NULL,
    ADD COLUMN cancellation_fee DECIMAL(10, 2) NULL;

ALTER TABLE payments
    ADD COLUMN kind            VARCHAR(20)    NOT NULL DEFAULT 'TRIP_FARE',
    ADD COLUMN refunded_amount DECIMAL(10, 2) NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_payment_refunded CHECK (refunded_amount >= 0 AND refunded_amount <= amount);

CREATE TABLE refunds (
    id              BINARY(16)     NOT NULL,   -- also the idempotency key sent to the provider
    payment_id      BINARY(16)     NOT NULL,
    booking_id      BINARY(16)     NOT NULL,
    rider_id        BINARY(16)     NOT NULL,
    amount          DECIMAL(10, 2) NOT NULL,
    currency        CHAR(3)        NOT NULL,
    reason          VARCHAR(200)   NOT NULL,
    status          VARCHAR(12)    NOT NULL,   -- PENDING (outcome unknown or in flight), SUCCEEDED, FAILED
    idempotency_key VARCHAR(64)    NOT NULL,   -- chosen by the caller: a retried request is not a second refund
    provider_ref    VARCHAR(100)   NULL,
    failure_reason  VARCHAR(200)   NULL,
    requested_by    BINARY(16)     NOT NULL,   -- the admin
    created_at      TIMESTAMP(6)   NOT NULL,
    updated_at      TIMESTAMP(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_refund_payment FOREIGN KEY (payment_id) REFERENCES payments (id),
    CONSTRAINT uk_refund_key UNIQUE (payment_id, idempotency_key),
    CONSTRAINT ck_refund_amount CHECK (amount > 0),
    INDEX idx_refund_booking (booking_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
