package com.example.ubersocketserver;

import com.example.contracts.GeoPoint;

import java.time.Instant;

public record DriverLocationMessage(Long bookingId, GeoPoint position, Instant at) {
}
