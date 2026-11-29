-- Payments and invoices: one payment and at most one invoice per completed trip.

CREATE TABLE payments (
    id             BINARY(16)     NOT NULL,
    booking_id     BINARY(16)     NOT NULL,
    rider_id       BINARY(16)     NOT NULL,
    amount         DECIMAL(10, 2) NOT NULL,
    currency       CHAR(3)        NOT NULL,
    status         VARCHAR(12)    NOT NULL,   -- PENDING, SUCCEEDED, FAILED
    attempts       INT            NOT NULL,
    provider_ref   VARCHAR(100)   NULL,       -- the payment provider's own reference; never card data
    failure_reason VARCHAR(200)   NULL,
    created_at     TIMESTAMP(6)   NOT NULL,
    updated_at     TIMESTAMP(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_payment_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    -- the real guard against charging a trip twice, however many requests race
    CONSTRAINT uk_payment_booking UNIQUE (booking_id),
    CONSTRAINT ck_payment_amount CHECK (amount > 0),
    INDEX idx_payment_rider (rider_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

CREATE TABLE invoices (
    id             BINARY(16)     NOT NULL,
    booking_id     BINARY(16)     NOT NULL,
    invoice_number VARCHAR(30)    NOT NULL,
    rider_id       BINARY(16)     NOT NULL,
    driver_id      BINARY(16)     NOT NULL,
    service_type   VARCHAR(20)    NOT NULL,
    distance_km    DECIMAL(8, 2)  NOT NULL,
    minutes        INT            NOT NULL,
    fare_source    VARCHAR(10)    NOT NULL,
    subtotal       DECIMAL(10, 2) NOT NULL,   -- total without tax
    tax_rate       DECIMAL(5, 4)  NOT NULL,   -- e.g. 0.0500; fares are tax-inclusive
    tax_amount     DECIMAL(10, 2) NOT NULL,
    total          DECIMAL(10, 2) NOT NULL,   -- what the rider paid
    currency       CHAR(3)        NOT NULL,
    issued_at      TIMESTAMP(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_invoice_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT uk_invoice_booking UNIQUE (booking_id),
    CONSTRAINT uk_invoice_number UNIQUE (invoice_number),
    INDEX idx_invoice_rider (rider_id, issued_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Invoice numbers run 1, 2, 3 without gaps: the counter row is locked by the UPDATE until the invoice commits,
-- and a rollback gives the number back.
CREATE TABLE invoice_counter (
    id          INT    NOT NULL,
    last_number BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO invoice_counter (id, last_number) VALUES (1, 0);
