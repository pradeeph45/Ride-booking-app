-- Credit notes: one per successful refund of an invoiced trip fare. Numbered CN-000001, 000002... without gaps,
-- using the same locked-counter trick as invoices.
CREATE TABLE credit_note_counter (
    id          INT    NOT NULL,
    last_number BIGINT NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

INSERT INTO credit_note_counter (id, last_number) VALUES (1, 0);

CREATE TABLE credit_notes (
    id                 BINARY(16)     NOT NULL,
    credit_note_number VARCHAR(30)    NOT NULL,
    invoice_id         BINARY(16)     NOT NULL,
    invoice_number     VARCHAR(30)    NOT NULL,   -- copied: the credit note stays readable on its own
    booking_id         BINARY(16)     NOT NULL,
    refund_id          BINARY(16)     NOT NULL,
    rider_id           BINARY(16)     NOT NULL,
    subtotal           DECIMAL(10, 2) NOT NULL,   -- the refunded amount without tax
    tax_rate           DECIMAL(5, 4)  NOT NULL,   -- the rate frozen on the original invoice
    tax_amount         DECIMAL(10, 2) NOT NULL,
    total              DECIMAL(10, 2) NOT NULL,   -- what went back to the rider
    currency           CHAR(3)        NOT NULL,
    issued_at          TIMESTAMP(6)   NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_credit_note_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id),
    CONSTRAINT fk_credit_note_refund FOREIGN KEY (refund_id) REFERENCES refunds (id),
    -- a refund gets exactly one credit note, however often its result is written
    CONSTRAINT uk_credit_note_refund UNIQUE (refund_id),
    CONSTRAINT uk_credit_note_number UNIQUE (credit_note_number),
    INDEX idx_credit_note_booking (booking_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- A rider's saved payment method, as the payment provider's own references. Never card numbers or any card data.
CREATE TABLE rider_payment_methods (
    rider_id                   BINARY(16)   NOT NULL,
    provider_customer_id       VARCHAR(100) NOT NULL,   -- the provider's customer, created by us
    provider_payment_method_id VARCHAR(100) NULL,       -- set once the rider has completed the provider's setup step
    created_at                 TIMESTAMP(6) NOT NULL,
    updated_at                 TIMESTAMP(6) NOT NULL,
    PRIMARY KEY (rider_id),
    CONSTRAINT uk_provider_customer UNIQUE (provider_customer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
