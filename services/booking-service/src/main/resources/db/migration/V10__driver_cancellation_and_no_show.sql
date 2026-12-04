-- Driver cancellations and rider no-shows.
--   bookings.arrived_at : when the driver reached the pickup; the no-show wait counts from here
--   idx_history_actor   : how many times a driver cancelled recently (used to rank drivers in matching)
-- New values (no schema change needed, the columns are plain strings):
--   bookings.status  : NO_SHOW
--   ride_offers.status: RELEASED (accepted, then the driver cancelled)

ALTER TABLE bookings
    ADD COLUMN arrived_at TIMESTAMP(6) NULL;

ALTER TABLE booking_status_history
    ADD INDEX idx_history_actor (actor_id, changed_at);
