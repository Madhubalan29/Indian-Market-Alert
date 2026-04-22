package com.example.stockalert.entity;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
@NoArgsConstructor
@Entity
@Table(name = "alert_history")
public class AlertHistory {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rule_id")
    private AlertRule rule;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String symbol;

    @Column(name = "rule_type", nullable = false)
    private String ruleType;

    @Column(name = "triggered_value", precision = 18, scale = 4)
    private BigDecimal triggeredValue;

    @Column(name = "threshold_value", precision = 18, scale = 4)
    private BigDecimal thresholdValue;

    @Column(nullable = false)
    private String message;

    @CreationTimestamp
    @Column(name = "triggered_at")
    private Instant triggeredAt;

    @OneToMany(mappedBy = "alertHistory", cascade = CascadeType.ALL)
    private List<DeliveryLog> deliveryLogs;
}