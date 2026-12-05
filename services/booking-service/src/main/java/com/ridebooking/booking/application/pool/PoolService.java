package com.ridebooking.booking.application.pool;

import com.ridebooking.booking.application.PoolProperties;
import com.ridebooking.booking.domain.Booking;
import com.ridebooking.booking.domain.BookingRepository;
import com.ridebooking.booking.domain.BookingStatus;
import com.ridebooking.booking.domain.PoolNotAvailableException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Decides who can share a car. A new rider may join a driver only while NOBODY in that car has been picked up yet
 * (everyone is still MATCHED or ARRIVED), the car has a free seat, and the newcomer's route is close to every
 * rider's already in it. Once the first rider is on board the group is closed: a detour mid-trip is not offered.
 */
@Service
public class PoolService {

    /** A driver who could take one more rider, and how far that rider's pickup is from the nearest one already in the car. */
    public record PoolHost(UUID driverId, double pickupDistanceKm) {}

    private final BookingRepository bookings;
    private final PoolProperties props;

    public PoolService(BookingRepository bookings, PoolProperties props) {
        this.bookings = bookings;
        this.props = props;
    }

    /** Drivers (with a shared ride under way) who could take {@code ride} as an extra rider right now, nearest first. */
    public List<PoolHost> hostsFor(Booking ride) {
        Map<UUID, List<Booking>> byDriver = new LinkedHashMap<>();
        for (Booking member : bookings.findActivePoolMembers(ride.getServiceType())) {
            byDriver.computeIfAbsent(member.getDriverId(), d -> new ArrayList<>()).add(member);
        }
        List<PoolHost> hosts = new ArrayList<>();
        byDriver.forEach((driverId, members) -> {
            if (canJoin(ride, members)) {
                double nearest = members.stream().mapToDouble(m -> PoolRules.km(ride.getPickup(), m.getPickup())).min().orElse(0);
                hosts.add(new PoolHost(driverId, nearest));
            }
        });
        hosts.sort(Comparator.comparingDouble(PoolHost::pickupDistanceKm));
        return hosts;
    }

    boolean canJoin(Booking ride, List<Booking> members) {
        return members.size() < props.maxRiders()
                && members.stream().allMatch(m -> m.isPoolRequested()
                        && (m.getStatus() == BookingStatus.MATCHED || m.getStatus() == BookingStatus.ARRIVED)
                        && PoolRules.compatible(ride, m, props));
    }

    /**
     * Called when {@code driverId} accepts a shared ride: the group the ride belongs to. A driver with no other ride
     * starts a new group (its id is the ride's own id); a driver already carrying shared riders must still be able
     * to take this one, checked again under a lock because things change between the offer and the accept.
     *
     * @throws PoolNotAvailableException when the driver can no longer take this rider
     */
    public UUID groupFor(UUID driverId, Booking ride) {
        List<Booking> others = bookings.lockActiveFor(driverId).stream()
                .filter(b -> !b.getId().equals(ride.getId())).toList();
        if (others.isEmpty()) {
            return ride.getId();
        }
        if (!canJoin(ride, others)) {
            throw new PoolNotAvailableException();
        }
        UUID group = others.get(0).getPoolGroupId();
        return group != null ? group : others.get(0).getId();
    }
}
