package com.example.ubersocketserver;

/** What a driver receives. It says nothing about the rider or the other drivers. */
public record RideOfferMessage(Long bookingId) {
}
