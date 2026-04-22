package com.example.stockalert.notification;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

/**
 * Common interface all notification channels implement.
 * Each channel gets a Recipient (with channel-specific fields)
 * and a NotificationPayload, and returns a provider message ID.
 */
public interface NotificationChannel {

    /**
     * Send a notification. Returns provider's message ID on success.
     * Throws RuntimeException on failure (dispatcher catches and logs).
     */
    String send(Recipient recipient, NotificationPayload payload);

    /**
     * Recipient details — each channel uses what it needs.
     */
    @Data
    @Builder
    class Recipient {
        private String email;
        private String telegramChatId;
        private String whatsappNumber;
        private String pushEndpoint;
        private String pushAuth;
        private String pushP256dh;
    }
}

// ── Notification Payload ──────────────────────────────────────────────────────

// (in same package for simplicity)
