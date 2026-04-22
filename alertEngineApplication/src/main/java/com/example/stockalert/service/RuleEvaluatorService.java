package com.example.stockalert.service;

import com.example.stockalert.dto.KafkaDtos;
import com.example.stockalert.entity.AlertRule;
import com.example.stockalert.entity.User;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * RuleEvaluatorService — the brain of the alert engine.
 *
 * Takes an incoming event (PriceTick, MarketEvent, or ExpiryAlert) and a list
 * of AlertRules, evaluates each rule, and returns triggered alerts.
 *
 * Supports 12 rule types:
 *   1.  PRICE_ABOVE              — current price > threshold
 *   2.  PRICE_BELOW              — current price < threshold
 *   3.  PERCENT_CHANGE_UP        — % change since prev_close >= threshold
 *   4.  PERCENT_CHANGE_DOWN      — % change since prev_close <= -threshold
 *   5.  CIRCUIT_HIT_UPPER        — stock hit upper circuit
 *   6.  CIRCUIT_HIT_LOWER        — stock hit lower circuit
 *   7.  BULK_DEAL                — bulk or block deal detected
 *   8.  EXPIRY_REMINDER          — F&O expiry coming up
 *   9.  HIGH_52W                 — stock hit 52-week high
 *   10. LOW_52W                  — stock hit 52-week low
 *   11. INDEX_MOVE_UP            — index moved up by >= threshold %
 *   12. INDEX_MOVE_DOWN          — index moved down by >= threshold %
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RuleEvaluatorService {

    @Data
    @Builder
    public static class TriggeredAlert {
        private UUID ruleId;
        private UUID userId;
        private String symbol;
        private String ruleType;
        private Double triggeredValue;
        private Double thresholdValue;
        private String message;
        private String userEmail;
        private String telegramChatId;
        private String whatsappNumber;
        private String[] preferredChannels;
        private Integer maxAlertsPerHour;
        private Integer dedupWindowMinutes;
    }

    /**
     * Evaluate a price tick against a list of active rules for that symbol.
     * Returns list of triggered alerts.
     */
    public List<TriggeredAlert> evaluatePriceTick(
            KafkaDtos.PriceTick tick,
            List<AlertRule> rules) {

        List<TriggeredAlert> triggered = new ArrayList<>();

        for (AlertRule rule : rules) {
            if (!rule.getIsActive() || !rule.getSymbol().equals(tick.getSymbol())) {
                continue;
            }

            Optional<TriggeredAlert> alert = switch (rule.getRuleType()) {
                case "PRICE_ABOVE" -> evaluatePriceAbove(tick, rule);
                case "PRICE_BELOW" -> evaluatePriceBelow(tick, rule);
                case "PERCENT_CHANGE_UP" -> evaluatePercentChangeUp(tick, rule);
                case "PERCENT_CHANGE_DOWN" -> evaluatePercentChangeDown(tick, rule);
                default -> Optional.empty();
            };

            alert.ifPresent(triggered::add);
        }

        return triggered;
    }

    /**
     * Evaluate a market event (circuit, bulk deal, 52W, index move).
     */
    public List<TriggeredAlert> evaluateMarketEvent(
            KafkaDtos.MarketEvent event,
            List<AlertRule> rules) {

        List<TriggeredAlert> triggered = new ArrayList<>();

        for (AlertRule rule : rules) {
            if (!rule.getIsActive()) continue;

            // Symbol match — or wildcard for index rules
            boolean symbolMatch = rule.getSymbol().equals(event.getSymbol())
                    || event.getSymbol().startsWith("NIFTY") && rule.getSymbol().startsWith("NIFTY");

            if (!symbolMatch) continue;

            Optional<TriggeredAlert> alert = switch (rule.getRuleType()) {
                case "CIRCUIT_HIT_UPPER" -> evaluateCircuitUpper(event, rule);
                case "CIRCUIT_HIT_LOWER" -> evaluateCircuitLower(event, rule);
                case "BULK_DEAL" -> evaluateBulkDeal(event, rule);
                case "HIGH_52W" -> evaluate52WHighLow(event, rule, "HIGH_52W");
                case "LOW_52W" -> evaluate52WHighLow(event, rule, "LOW_52W");
                case "INDEX_MOVE_UP" -> evaluateIndexMove(event, rule, "UP");
                case "INDEX_MOVE_DOWN" -> evaluateIndexMove(event, rule, "DOWN");
                default -> Optional.empty();
            };

            alert.ifPresent(triggered::add);
        }

        return triggered;
    }

    /**
     * Evaluate an F&O expiry alert against users who have EXPIRY_REMINDER rules.
     */
    public List<TriggeredAlert> evaluateExpiryAlert(
            KafkaDtos.ExpiryAlert expiryAlert,
            List<AlertRule> rules) {

        List<TriggeredAlert> triggered = new ArrayList<>();

        for (AlertRule rule : rules) {
            if (!rule.getIsActive() || !"EXPIRY_REMINDER".equals(rule.getRuleType())) {
                continue;
            }

            // EXPIRY_REMINDER rules can have symbol = specific (e.g. NIFTY) or "ALL"
            String ruleSymbol = rule.getSymbol();
            if (!"ALL".equals(ruleSymbol) && !ruleSymbol.startsWith("NIFTY")) {
                continue;
            }

            triggered.add(buildAlert(rule,
                    "EXPIRY_REMINDER",
                    expiryAlert.getSymbol(),
                    null,
                    null,
                    expiryAlert.getMessage()
            ));
        }

        return triggered;
    }

    // ── Individual Rule Evaluators ────────────────────────────────────────────

    private Optional<TriggeredAlert> evaluatePriceAbove(KafkaDtos.PriceTick tick, AlertRule rule) {
        if (rule.getThresholdValue() == null) return Optional.empty();

        double threshold = rule.getThresholdValue().doubleValue();
        double current = tick.getCurrentPrice();

        if (current >= threshold) {
            String msg = String.format(
                    "🚨 PRICE ALERT: %s crossed ₹%.2f — currently at ₹%.2f (%.2f%% change)",
                    tick.getSymbol(), threshold, current, tick.getChangePct()
            );
            return Optional.of(buildAlert(rule, "PRICE_ABOVE", tick.getSymbol(), current, threshold, msg));
        }
        return Optional.empty();
    }

    private Optional<TriggeredAlert> evaluatePriceBelow(KafkaDtos.PriceTick tick, AlertRule rule) {
        if (rule.getThresholdValue() == null) return Optional.empty();

        double threshold = rule.getThresholdValue().doubleValue();
        double current = tick.getCurrentPrice();

        if (current <= threshold) {
            String msg = String.format(
                    "📉 PRICE ALERT: %s dropped below ₹%.2f — currently at ₹%.2f (%.2f%% change)",
                    tick.getSymbol(), threshold, current, tick.getChangePct()
            );
            return Optional.of(buildAlert(rule, "PRICE_BELOW", tick.getSymbol(), current, threshold, msg));
        }
        return Optional.empty();
    }

    private Optional<TriggeredAlert> evaluatePercentChangeUp(KafkaDtos.PriceTick tick, AlertRule rule) {
        if (rule.getThresholdValue() == null) return Optional.empty();

        double threshold = rule.getThresholdValue().doubleValue();
        double changePct = tick.getChangePct() != null ? tick.getChangePct() : 0;

        if (changePct >= threshold) {
            String msg = String.format(
                    "📈 %s is up %.2f%% today — currently ₹%.2f (prev close: ₹%.2f)",
                    tick.getSymbol(), changePct, tick.getCurrentPrice(), tick.getPrevClose()
            );
            return Optional.of(buildAlert(rule, "PERCENT_CHANGE_UP", tick.getSymbol(), changePct, threshold, msg));
        }
        return Optional.empty();
    }

    private Optional<TriggeredAlert> evaluatePercentChangeDown(KafkaDtos.PriceTick tick, AlertRule rule) {
        if (rule.getThresholdValue() == null) return Optional.empty();

        double threshold = rule.getThresholdValue().doubleValue();
        double changePct = tick.getChangePct() != null ? tick.getChangePct() : 0;

        if (changePct <= -threshold) {
            String msg = String.format(
                    "📉 %s is down %.2f%% today — currently ₹%.2f (prev close: ₹%.2f)",
                    tick.getSymbol(), Math.abs(changePct), tick.getCurrentPrice(), tick.getPrevClose()
            );
            return Optional.of(buildAlert(rule, "PERCENT_CHANGE_DOWN", tick.getSymbol(), changePct, -threshold, msg));
        }
        return Optional.empty();
    }

    private Optional<TriggeredAlert> evaluateCircuitUpper(KafkaDtos.MarketEvent event, AlertRule rule) {
        if (!"CIRCUIT_UPPER".equals(event.getEventType())) return Optional.empty();

        Double circuitPrice = getDouble(event.getData(), "circuit_price");
        String msg = String.format(
                "⚡ UPPER CIRCUIT: %s has hit the upper circuit breaker at ₹%.2f! " +
                        "Trading may be restricted. %s",
                event.getSymbol(),
                circuitPrice != null ? circuitPrice : 0,
                event.getDescription()
        );
        return Optional.of(buildAlert(rule, "CIRCUIT_HIT_UPPER", event.getSymbol(), circuitPrice, null, msg));
    }

    private Optional<TriggeredAlert> evaluateCircuitLower(KafkaDtos.MarketEvent event, AlertRule rule) {
        if (!"CIRCUIT_LOWER".equals(event.getEventType())) return Optional.empty();

        Double circuitPrice = getDouble(event.getData(), "circuit_price");
        String msg = String.format(
                "🔴 LOWER CIRCUIT: %s has hit the lower circuit breaker at ₹%.2f! " +
                        "Heavy selling pressure. %s",
                event.getSymbol(),
                circuitPrice != null ? circuitPrice : 0,
                event.getDescription()
        );
        return Optional.of(buildAlert(rule, "CIRCUIT_HIT_LOWER", event.getSymbol(), circuitPrice, null, msg));
    }

    private Optional<TriggeredAlert> evaluateBulkDeal(KafkaDtos.MarketEvent event, AlertRule rule) {
        if (!"BULK_DEAL".equals(event.getEventType()) && !"BLOCK_DEAL".equals(event.getEventType())) {
            return Optional.empty();
        }

        String msg = String.format("💼 %s | %s", event.getEventType(), event.getDescription());
        return Optional.of(buildAlert(rule, "BULK_DEAL", event.getSymbol(), null, null, msg));
    }

    private Optional<TriggeredAlert> evaluate52WHighLow(KafkaDtos.MarketEvent event, AlertRule rule, String ruleType) {
        if (!event.getEventType().equals(ruleType)) return Optional.empty();

        String emoji = "HIGH_52W".equals(ruleType) ? "🚀" : "📉";
        String msg = String.format("%s 52-WEEK %s: %s",
                emoji,
                "HIGH_52W".equals(ruleType) ? "HIGH" : "LOW",
                event.getDescription()
        );
        return Optional.of(buildAlert(rule, ruleType, event.getSymbol(), null, null, msg));
    }

    private Optional<TriggeredAlert> evaluateIndexMove(KafkaDtos.MarketEvent event, AlertRule rule, String direction) {
        if (!"INDEX_MOVE".equals(event.getEventType())) return Optional.empty();

        String moveDir = (String) event.getData().getOrDefault("move_direction", "");
        if (!direction.equals(moveDir)) return Optional.empty();

        // Check if threshold matches (rule.thresholdValue = minimum % move user cares about)
        Double changePct = getDouble(event.getData(), "change_pct");
        if (rule.getThresholdValue() != null && changePct != null) {
            if (Math.abs(changePct) < rule.getThresholdValue().doubleValue()) {
                return Optional.empty();
            }
        }

        String emoji = "UP".equals(direction) ? "📈" : "📉";
        String msg = String.format("%s INDEX MOVE: %s %s%.2f%% | %s",
                emoji,
                event.getSymbol(),
                "UP".equals(direction) ? "+" : "",
                changePct != null ? changePct : 0,
                event.getDescription()
        );
        return Optional.of(buildAlert(rule, "INDEX_MOVE_" + direction, event.getSymbol(), changePct, null, msg));
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private TriggeredAlert buildAlert(AlertRule rule, String ruleType, String symbol,
                                       Double triggeredValue, Double thresholdValue, String message) {
        User user = rule.getUser();
        return TriggeredAlert.builder()
                .ruleId(rule.getId())
                .userId(user.getId())
                .symbol(symbol)
                .ruleType(ruleType)
                .triggeredValue(triggeredValue)
                .thresholdValue(thresholdValue != null ? thresholdValue
                        : (rule.getThresholdValue() != null ? rule.getThresholdValue().doubleValue() : null))
                .message(message)
                .userEmail(user.getEmail())
                .telegramChatId(user.getTelegramChatId())
                .whatsappNumber(user.getWhatsappNumber())
                .preferredChannels(user.getPreferredChannels())
                .maxAlertsPerHour(user.getMaxAlertsPerHour())
                .dedupWindowMinutes(rule.getDedupWindowMinutes())
                .build();
    }

    private Double getDouble(java.util.Map<String, Object> data, String key) {
        if (data == null || !data.containsKey(key)) return null;
        Object val = data.get(key);
        if (val instanceof Number n) return n.doubleValue();
        if (val instanceof String s) {
            try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
        }
        return null;
    }
}