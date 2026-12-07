package com.ridebooking.booking;

import com.ridebooking.booking.application.notifications.ReceiverNotifier;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Remembers the texts that would have gone to parcel receivers. */
public class RecordingReceiverNotifier implements ReceiverNotifier {

    public record Text(String phone, String message) {}

    private final List<Text> sent = new CopyOnWriteArrayList<>();
    private volatile boolean failing;

    @Override
    public void send(String phone, String message) {
        if (failing) {
            throw new IllegalStateException("provider is down");
        }
        sent.add(new Text(phone, message));
    }

    public List<Text> sent() {
        return List.copyOf(sent);
    }

    public void failing(boolean failing) {
        this.failing = failing;
    }

    public void clear() {
        sent.clear();
        failing = false;
    }
}
