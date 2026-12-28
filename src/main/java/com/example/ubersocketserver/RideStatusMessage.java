package com.example.ubersocketserver;

import com.example.contracts.BookingStatus;

/** An app ignores a message whose {@code revision} is not higher than the one it shows. */
public record RideStatusMessage(Long bookingId, BookingStatus status, Long driverId, int revision) {
}
