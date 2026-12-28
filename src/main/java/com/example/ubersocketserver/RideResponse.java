package com.example.ubersocketserver;

/** A driver's answer to a ride offer. */
public record RideResponse(Boolean response, Long bookingId) {
}
