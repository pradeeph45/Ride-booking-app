-- Surge pricing: the multiplier that was applied to the quoted fare (1.00 = none), kept so a fare can be explained later.
ALTER TABLE bookings
    ADD COLUMN surge_multiplier DECIMAL(4,2) NOT NULL DEFAULT 1.00;
