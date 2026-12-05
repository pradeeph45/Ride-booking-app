-- Pooling: riders going the same way share one driver at a discounted fare.
--   pool_requested : the rider chose to share the ride (fixed at booking)
--   pool_group_id  : the riders in one car share this id (the first rider's booking id); set when a driver accepts
ALTER TABLE bookings
    ADD COLUMN pool_requested BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN pool_group_id  BINARY(16) NULL,
    ADD INDEX idx_bookings_pool (pool_requested, status, driver_id),
    ADD INDEX idx_bookings_driver_status (driver_id, status);
