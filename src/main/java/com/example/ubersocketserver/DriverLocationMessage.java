package com.example.ubersocketserver;

import com.example.contracts.GeoPoint;

import java.time.Instant;

/** {@code arrivesAt} is for the pickup, or for the destination once the ride has started. */
public record DriverLocationMessage(Long bookingId, GeoPoint position, Instant at, Instant arrivesAt) {
}
