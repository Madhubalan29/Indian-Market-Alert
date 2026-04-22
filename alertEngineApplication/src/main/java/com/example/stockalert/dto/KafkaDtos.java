package com.example.stockalert.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * DTOs matching the Python Pydantic models exactly.
 * These deserialize messages from Kafka topics.
 */
public class KafkaDtos {

    // ── price-tick topic ──────────────────────────────────────────────────────

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PriceTick {
        private String symbol;
        private String exchange;
        private Instant timestamp;

        @JsonProperty("current_price")
        private Double currentPrice;

        @JsonProperty("open_price")
        private Double openPrice;

        @JsonProperty("high_price")
        private Double highPrice;

        @JsonProperty("low_price")
        private Double lowPrice;

        @JsonProperty("prev_close")
        private Double prevClose;

        private Long volume;
        private Double change;

        @JsonProperty("change_pct")
        private Double changePct;

        @JsonProperty("week_52_high")
        private Double week52High;

        @JsonProperty("week_52_low")
        private Double week52Low;

        @JsonProperty("upper_circuit")
        private Double upperCircuit;

        @JsonProperty("lower_circuit")
        private Double lowerCircuit;

        @JsonProperty("is_market_open")
        private Boolean isMarketOpen;

        private String session;
    }

    // ── market-event topic ────────────────────────────────────────────────────

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MarketEvent {
        @JsonProperty("event_id")
        private String eventId;

        @JsonProperty("event_type")
        private String eventType;   // CIRCUIT_UPPER, CIRCUIT_LOWER, BULK_DEAL, BLOCK_DEAL, INDEX_MOVE, HIGH_52W, LOW_52W

        private String symbol;
        private String exchange;
        private Instant timestamp;
        private String description;
        private Map<String, Object> data;
    }

    // ── expiry-alert topic ────────────────────────────────────────────────────

    @Data
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExpiryAlert {
        @JsonProperty("alert_type")
        private String alertType;   // EXPIRY_24H, EXPIRY_2H, EXPIRY_30MIN

        @JsonProperty("expiry_date")
        private String expiryDate;

        @JsonProperty("expiry_kind")
        private String expiryKind;  // WEEKLY, MONTHLY

        private String series;

        @JsonProperty("hours_until")
        private Double hoursUntil;

        private String symbol;

        private String message;
        private Instant timestamp;
    }
}