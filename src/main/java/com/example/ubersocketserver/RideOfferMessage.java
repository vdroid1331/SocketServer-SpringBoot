package com.example.ubersocketserver;

import com.example.contracts.GeoPoint;
import com.example.contracts.RideOffersChanged;

import java.time.Instant;

/**
 * What a driver receives. It says nothing about the rider or the other drivers. When {@code open} is false, the offer is gone.
 *
 * @param details what kind of ride it is
 */
public record RideOfferMessage(Long bookingId, boolean open, GeoPoint pickup, GeoPoint destination, Long farePaise, Instant expiresAt, RideOffersChanged.Details details) {
}
