package com.example.ubersocketserver;

import jakarta.validation.constraints.NotNull;

/** A driver's answer to a ride offer. */
public record RideResponse(@NotNull Boolean response, @NotNull Long bookingId) {
}
