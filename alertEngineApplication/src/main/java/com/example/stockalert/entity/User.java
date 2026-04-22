package com.example.stockalert.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(unique = true, nullable = false)
    private String email;

    @Column(nullable = false)
    private String name;

    @Column(name = "telegram_chat_id")
    private String telegramChatId;

    @Column(name = "whatsapp_number")
    private String whatsappNumber;

    @Column(name = "push_endpoint")
    private String pushEndpoint;

    @Column(name = "push_auth")
    private String pushAuth;

    @Column(name = "push_p256dh")
    private String pushP256dh;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "preferred_channels", columnDefinition = "text[]")
    private String[] preferredChannels = {"EMAIL"};

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "max_alerts_per_hour")
    private Integer maxAlertsPerHour = 10;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;
}