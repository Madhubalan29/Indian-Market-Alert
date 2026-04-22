package com.example.stockalert.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "delivery_log")
public class DeliveryLog {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_history_id", nullable = false)
    private AlertHistory alertHistory;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String channel; // EMAIL, TELEGRAM, WHATSAPP, PUSH

    @Column(nullable = false)
    private String status = "PENDING"; // PENDING, SENT, FAILED, RETRYING

    @Column(name = "attempt_count")
    private Integer attemptCount = 0;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "error_message")
    private String errorMessage;

    @Column(name = "provider_message_id")
    private String providerMessageId;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;
}