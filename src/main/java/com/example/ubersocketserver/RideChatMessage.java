package com.example.ubersocketserver;

import com.example.contracts.App;

import java.time.Instant;

public record RideChatMessage(Long bookingId, Long messageId, App sender, String body, Instant at) {
}
