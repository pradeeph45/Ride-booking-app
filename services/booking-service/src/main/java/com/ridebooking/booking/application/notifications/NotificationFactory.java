package com.ridebooking.booking.application.notifications;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Who is told what for each event. Pure rules, no database: easy to read and to test. */
public final class NotificationFactory {

    private NotificationFactory() {}

    public record Draft(UUID userId, String audience, String title, String body) { }

    public static List<Draft> draftsFor(BookingEvent e) {
        List<Draft> out = new ArrayList<>();
        switch (e.type()) {
            case RIDE_MATCHED -> out.add(rider(e, "Driver on the way", "A driver accepted your ride and is heading to your pickup."));
            case DRIVER_ARRIVED -> out.add(rider(e, "Your driver has arrived", "Meet your driver at the pickup point."));
            case TRIP_STARTED -> out.add(rider(e, "Trip started", "Your trip has begun. Have a safe ride."));
            case TRIP_COMPLETED -> {
                out.add(rider(e, "Trip completed", "Your fare is " + money(e) + "."));
                if (e.driverId() != null) {
                    out.add(new Draft(e.driverId(), "DRIVER", "Trip completed", "Fare for this trip: " + money(e) + "."));
                }
            }
            case RIDE_CANCELLED -> {
                // the rider cancelled it themselves, so only the driver (if one was already on the way) needs telling
                if (e.driverId() != null) {
                    out.add(new Draft(e.driverId(), "DRIVER", "Ride cancelled", "The rider cancelled this ride."));
                }
            }
            case DRIVER_CANCELLED -> out.add(rider(e, "Your driver cancelled", "Your driver had to cancel. We are finding you another driver, no charge."));
            case RIDE_NO_SHOW -> out.add(rider(e, "Ride closed", "Your driver waited at the pickup and the ride was closed because we could not reach you there."));
            case RIDE_EXPIRED -> out.add(rider(e, "No driver found", "No driver accepted your ride. Please try again."));
            case RIDE_SCHEDULED -> out.add(rider(e, "Ride scheduled", "Your ride is booked. We will start looking for your driver shortly before pickup."));
            case SCHEDULED_SEARCH_STARTED -> out.add(rider(e, "Finding your driver", "Your scheduled ride is coming up and we are looking for a driver now."));
            case SCHEDULED_STILL_SEARCHING -> out.add(rider(e, "Still looking for a driver",
                    "We have not found a driver for your scheduled ride yet. You can change the pickup time or cancel from your trips."));
            case SCHEDULED_NO_DRIVER -> out.add(rider(e, "No driver found",
                    "We could not find a driver for your scheduled ride. Please book again or choose another time."));
            case RIDE_RESCHEDULED -> out.add(rider(e, "Pickup time changed", "Your scheduled ride has a new pickup time. We will look for a driver shortly before it."));
            case POOL_RIDER_JOINED -> out.add(rider(e, "Another rider joined your car",
                    "A rider going your way is now sharing your car. Your driver may make a short stop to pick them up."));
            case PARCEL_PICKED_UP -> out.add(rider(e, "Parcel picked up", "Your driver has your parcel and is on the way. Give the delivery code to the receiver."));
            case PARCEL_DELIVERED -> {
                out.add(rider(e, "Parcel delivered", "Your parcel was delivered. Fare " + money(e) + "."));
                if (e.driverId() != null) {
                    out.add(new Draft(e.driverId(), "DRIVER", "Delivery completed", "Fare for this delivery: " + money(e) + "."));
                }
            }
            case PAYMENT_SUCCEEDED -> out.add(rider(e, "Payment received",
                    money(e) + " paid." + (e.invoiceNumber() == null ? "" : " Invoice " + e.invoiceNumber() + " is ready.")));
            case PAYMENT_REFUNDED -> out.add(rider(e, "Refund issued", money(e) + " is on its way back to you."));
            case PAYMENT_FAILED -> out.add(rider(e, "Payment failed", "We could not charge " + money(e) + ". Open the trip to try again."));
        }
        return out;
    }

    private static Draft rider(BookingEvent e, String title, String body) {
        return new Draft(e.riderId(), "RIDER", title, body);
    }

    static String money(BookingEvent e) {
        if (e.amount() == null) {
            return "the fare";
        }
        String symbol = "INR".equals(e.currency()) ? "₹" : (e.currency() == null ? "" : e.currency() + " ");
        return symbol + e.amount().setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
