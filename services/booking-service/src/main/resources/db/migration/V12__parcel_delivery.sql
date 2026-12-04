-- Parcel delivery. A parcel is a normal booking (same matching, tracking, payment) plus a details row.
--   bookings.is_parcel          : true for a parcel delivery
--   parcel_details.delivery_code: 4 digits shown only to the sender; the driver must enter it to complete the delivery
--   parcel_details.failed_attempts: wrong codes entered so far; the code locks after the configured maximum

ALTER TABLE bookings
    ADD COLUMN is_parcel BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE parcel_details (
    booking_id      BINARY(16)   NOT NULL,
    sender_name     VARCHAR(80)  NOT NULL,
    sender_phone    VARCHAR(20)  NOT NULL,
    receiver_name   VARCHAR(80)  NOT NULL,
    receiver_phone  VARCHAR(20)  NOT NULL,
    size            VARCHAR(10)  NOT NULL,
    weight_kg       DECIMAL(5,2) NOT NULL,
    description     VARCHAR(200) NOT NULL,
    notes           VARCHAR(255) NULL,
    delivery_code   CHAR(4)      NOT NULL,
    failed_attempts INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (booking_id),
    CONSTRAINT fk_parcel_booking FOREIGN KEY (booking_id) REFERENCES bookings (id)
);
