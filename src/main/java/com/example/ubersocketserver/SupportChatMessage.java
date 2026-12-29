package com.example.ubersocketserver;

import java.time.Instant;

/** @param messageId empty while the assistant is still writing. {@code body} then has everything written so far */
public record SupportChatMessage(Long conversationId, String status, Long messageId, String sender, String body, Instant at) {
}
