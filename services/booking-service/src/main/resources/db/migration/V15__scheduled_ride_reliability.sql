-- Scheduled-ride reliability.
--   search_notified_at : when the rider was told "we are now looking for your driver" (once per pickup time)
--   late_warning_at    : when the rider was told "still no driver, you can change the time" (once per pickup time)
-- Both are cleared when the rider reschedules, so the notices happen again for the new time.
ALTER TABLE bookings
    ADD COLUMN search_notified_at TIMESTAMP(6) NULL,
    ADD COLUMN late_warning_at    TIMESTAMP(6) NULL;
