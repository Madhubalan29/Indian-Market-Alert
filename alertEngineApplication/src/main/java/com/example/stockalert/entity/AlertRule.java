package com.example.stockalert.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "alert_rules", indexes = {
        @Index(name = "idx_rule_symbol", columnList = "symbol"),
        @Index(name = "idx_rule_active", columnList = "is_active"),
        @Index(name = "idx_rule_user", columnList = "user_id"),
})
public class AlertRule {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String symbol;

    /**
     * Supported rule types:
     * PRICE_ABOVE, PRICE_BELOW,
     * PERCENT_CHANGE_UP, PERCENT_CHANGE_DOWN,
     * CIRCUIT_HIT_UPPER, CIRCUIT_HIT_LOWER,
     * BULK_DEAL, EXPIRY_REMINDER,
     * HIGH_52W, LOW_52W,
     * INDEX_MOVE_UP, INDEX_MOVE_DOWN
     */
    @Column(name = "rule_type", nullable = false)
    private String ruleType;

    @Column(name = "threshold_value", precision = 18, scale = 4)
    private BigDecimal thresholdValue;

    @Column(name = "comparison_operator")
    private String comparisonOperator; // GT, LT, GTE, LTE

    @Column(name = "is_active")
    private Boolean isActive = true;

    @Column(name = "is_recurring")
    private Boolean isRecurring = true;

    @Column(name = "dedup_window_minutes")
    private Integer dedupWindowMinutes = 60;

    private String notes;

    @CreationTimestamp
    @Column(name = "created_at")
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "last_triggered_at")
    private Instant lastTriggeredAt;
}