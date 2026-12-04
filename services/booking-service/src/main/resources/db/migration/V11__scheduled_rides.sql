-- Scheduled rides.
--   scheduled_for      : the pickup time the rider asked for (NULL = ride now)
--   search_started_at  : when the search for a driver begins (scheduled_for minus the lead time);
--                        the "no driver found" window counts from here instead of created_at (NULL = created_at)

ALTER TABLE bookings
    ADD COLUMN scheduled_for     TIMESTAMP(6) NULL,
    ADD COLUMN search_started_at TIMESTAMP(6) NULL,
    ADD INDEX idx_bookings_scheduled (status, scheduled_for);
