package com.example.stockalert.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.stockalert.dto.KafkaDtos;
import com.example.stockalert.entity.AlertRule;
import com.example.stockalert.repository.AlertRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * KafkaConsumerService — three Kafka listeners:
 *   1. price-tick        → price rule evaluation
 *   2. market-event      → circuit/bulk/52W/index rule evaluation
 *   3. expiry-alert      → F&O expiry reminder rules
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaConsumerService {

    private final ObjectMapper objectMapper;
    private final AlertRuleRepository alertRuleRepository;
    private final RuleEvaluatorService ruleEvaluator;
    private final AlertDispatcherService alertDispatcher;
    private final RedisDeduplicator deduplicator;

    // ── 1. Price tick listener ────────────────────────────────────────────────

    @KafkaListener(
            topics = "${alert.kafka.topics.price-tick}",
            groupId = "alert-engine-price",
            concurrency = "3"
    )
    public void consumePriceTick(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            KafkaDtos.PriceTick tick = objectMapper.readValue(record.value(), KafkaDtos.PriceTick.class);

            // Fetch active rules for this symbol
            List<AlertRule> rules = alertRuleRepository.findActiveRulesForSymbol(tick.getSymbol());
            if (rules.isEmpty()) {
                ack.acknowledge();
                return;
            }

            // Evaluate rules
            List<RuleEvaluatorService.TriggeredAlert> triggered = ruleEvaluator.evaluatePriceTick(tick, rules);

            // Dedup + rate limit + dispatch
            processTriggeredAlerts(triggered);

            ack.acknowledge();

        } catch (Exception e) {
            log.error("Error processing price tick — partition={} offset={}: {}",
                    record.partition(), record.offset(), e.getMessage());
            // Acknowledge even on error to avoid poison pill — dead letter queue in prod
            ack.acknowledge();
        }
    }

    // ── 2. Market event listener ──────────────────────────────────────────────

    @KafkaListener(
            topics = "${alert.kafka.topics.market-event}",
            groupId = "alert-engine-events",
            concurrency = "2"
    )
    public void consumeMarketEvent(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            KafkaDtos.MarketEvent event = objectMapper.readValue(record.value(), KafkaDtos.MarketEvent.class);
            log.info("Market event: type={} symbol={}", event.getEventType(), event.getSymbol());

            // For circuit/bulk events — find rules across all users for this symbol
            List<AlertRule> rules = alertRuleRepository.findActiveRulesForSymbolAndTypes(
                    event.getSymbol(),
                    getRelevantRuleTypes(event.getEventType())
            );

            if (!rules.isEmpty()) {
                List<RuleEvaluatorService.TriggeredAlert> triggered = ruleEvaluator.evaluateMarketEvent(event, rules);
                processTriggeredAlerts(triggered);
            }

            ack.acknowledge();

        } catch (Exception e) {
            log.error("Error processing market event: {}", e.getMessage());
            ack.acknowledge();
        }
    }

    // ── 3. F&O expiry alert listener ──────────────────────────────────────────

    @KafkaListener(
            topics = "${alert.kafka.topics.expiry-alert}",
            groupId = "alert-engine-expiry",
            concurrency = "1"
    )
    public void consumeExpiryAlert(ConsumerRecord<String, String> record, Acknowledgment ack) {
        try {
            KafkaDtos.ExpiryAlert expiryAlert = objectMapper.readValue(record.value(), KafkaDtos.ExpiryAlert.class);
            log.info("Expiry alert: {} for {}", expiryAlert.getAlertType(), expiryAlert.getExpiryDate());

            // Find all users with EXPIRY_REMINDER rules
            List<AlertRule> rules = alertRuleRepository.findActiveRulesByType("EXPIRY_REMINDER");
            List<RuleEvaluatorService.TriggeredAlert> triggered = ruleEvaluator.evaluateExpiryAlert(expiryAlert, rules);
            processTriggeredAlerts(triggered);

            ack.acknowledge();

        } catch (Exception e) {
            log.error("Error processing expiry alert: {}", e.getMessage());
            ack.acknowledge();
        }
    }

    // ── Shared processing logic ───────────────────────────────────────────────

    private void processTriggeredAlerts(List<RuleEvaluatorService.TriggeredAlert> triggered) {
        for (RuleEvaluatorService.TriggeredAlert alert : triggered) {
            try {
                // 1. Redis deduplication check
                boolean isNew = deduplicator.shouldSendAlert(
                        alert.getUserId(),
                        alert.getSymbol(),
                        alert.getRuleType(),
                        alert.getDedupWindowMinutes() != null ? alert.getDedupWindowMinutes() : 60
                );
                if (!isNew) {
                    log.debug("Skipping duplicate alert: user={} symbol={} type={}",
                            alert.getUserId(), alert.getSymbol(), alert.getRuleType());
                    continue;
                }

                // 2. Rate limit check
                int maxPerHour = alert.getMaxAlertsPerHour() != null ? alert.getMaxAlertsPerHour() : 10;
                if (!deduplicator.isWithinRateLimit(alert.getUserId(), maxPerHour)) {
                    log.warn("Rate limit exceeded for user {}", alert.getUserId());
                    continue;
                }

                // 3. Dispatch the alert
                alertDispatcher.dispatch(alert);

            } catch (Exception e) {
                log.error("Error processing triggered alert for {}: {}", alert.getSymbol(), e.getMessage());
            }
        }
    }

    private List<String> getRelevantRuleTypes(String eventType) {
        return switch (eventType) {
            case "CIRCUIT_UPPER" -> List.of("CIRCUIT_HIT_UPPER");
            case "CIRCUIT_LOWER" -> List.of("CIRCUIT_HIT_LOWER");
            case "BULK_DEAL", "BLOCK_DEAL" -> List.of("BULK_DEAL");
            case "HIGH_52W" -> List.of("HIGH_52W");
            case "LOW_52W" -> List.of("LOW_52W");
            case "INDEX_MOVE" -> List.of("INDEX_MOVE_UP", "INDEX_MOVE_DOWN");
            default -> List.of();
        };
    }
}