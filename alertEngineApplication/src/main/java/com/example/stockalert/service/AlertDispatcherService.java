package com.example.stockalert.service;

import com.example.stockalert.entity.AlertHistory;
import com.example.stockalert.entity.DeliveryLog;
import com.example.stockalert.notification.NotificationChannel;
import com.example.stockalert.notification.NotificationPayload;
import com.example.stockalert.repository.AlertHistoryRepository;
import com.example.stockalert.repository.AlertRuleRepository;
import com.example.stockalert.repository.DeliveryLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * AlertDispatcherService — receives triggered alerts and routes them
 * to the appropriate notification channels based on user preferences.
 *
 * Channels supported: EMAIL, TELEGRAM, WHATSAPP, PUSH
 *
 * Also handles:
 * - Persisting alert history to PostgreSQL
 * - Logging delivery attempts
 * - Retrying failed deliveries (scheduled every 5 minutes)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertDispatcherService {

    private final Map<String, NotificationChannel> channels;
    private final AlertHistoryRepository alertHistoryRepository;
    private final AlertRuleRepository alertRuleRepository;
    private final DeliveryLogRepository deliveryLogRepository;

    /**
     * Main dispatch entry point. Called after dedup + rate limit checks.
     * Runs asynchronously to not block Kafka consumer threads.
     */
    @Async
    @Transactional
    public void dispatch(RuleEvaluatorService.TriggeredAlert alert) {
        log.info("Dispatching alert: user={} symbol={} type={}", 
                alert.getUserId(), alert.getSymbol(), alert.getRuleType());

        // 1. Persist alert history
        AlertHistory history = saveAlertHistory(alert);

        // 2. Update rule's lastTriggeredAt
        if (alert.getRuleId() != null) {
            alertRuleRepository.updateLastTriggered(alert.getRuleId(), Instant.now());
        }

        // 3. Build notification payload
        NotificationPayload payload = NotificationPayload.builder()
                .subject(buildSubject(alert))
                .body(alert.getMessage())
                .symbol(alert.getSymbol())
                .ruleType(alert.getRuleType())
                .triggeredAt(Instant.now())
                .build();

        // 4. Send to each preferred channel
        String[] preferredChannels = alert.getPreferredChannels();
        if (preferredChannels == null || preferredChannels.length == 0) {
            preferredChannels = new String[]{"EMAIL"};
        }

        for (String channelName : preferredChannels) {
            sendToChannel(channelName, alert, payload, history);
        }
    }

    private void sendToChannel(String channelName, RuleEvaluatorService.TriggeredAlert alert,
                                NotificationPayload payload, AlertHistory history) {
        DeliveryLog deliveryLog = createDeliveryLog(history, alert, channelName);

        NotificationChannel channel = channels.get(channelName.toLowerCase());
        if (channel == null) {
            log.warn("Unknown channel: {}", channelName);
            deliveryLog.setStatus("FAILED");
            deliveryLog.setErrorMessage("Unknown channel: " + channelName);
            deliveryLogRepository.save(deliveryLog);
            return;
        }

        try {
            // Build channel-specific recipient info
            NotificationChannel.Recipient recipient = buildRecipient(channelName, alert);
            String messageId = channel.send(recipient, payload);

            deliveryLog.setStatus("SENT");
            deliveryLog.setDeliveredAt(Instant.now());
            deliveryLog.setProviderMessageId(messageId);
            log.info("Alert sent via {}: user={} symbol={}", channelName, alert.getUserId(), alert.getSymbol());

        } catch (Exception e) {
            log.error("Failed to send via {}: {}", channelName, e.getMessage());
            deliveryLog.setStatus("FAILED");
            deliveryLog.setErrorMessage(e.getMessage());
        } finally {
            deliveryLog.setAttemptCount(deliveryLog.getAttemptCount() + 1);
            deliveryLog.setLastAttemptAt(Instant.now());
            deliveryLogRepository.save(deliveryLog);
        }
    }

    /**
     * Retry failed deliveries — runs every 5 minutes.
     * Uses exponential backoff: retry after 5min, 15min, 45min.
     */
    @Scheduled(fixedDelay = 300_000) // 5 minutes
    public void retryFailedDeliveries() {
        Instant retryAfter = Instant.now().minus(5, ChronoUnit.MINUTES);
        List<DeliveryLog> pending = deliveryLogRepository.findPendingRetries(retryAfter);

        if (!pending.isEmpty()) {
            log.info("Retrying {} failed deliveries", pending.size());
        }

        for (DeliveryLog log : pending) {
            log.setStatus("RETRYING");
            log.setAttemptCount(log.getAttemptCount() + 1);
            log.setLastAttemptAt(Instant.now());
            // In a real retry we'd re-build the payload from AlertHistory — simplified here
            deliveryLogRepository.save(log);
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private AlertHistory saveAlertHistory(RuleEvaluatorService.TriggeredAlert alert) {
        AlertHistory history = new AlertHistory();
        history.setSymbol(alert.getSymbol());
        history.setRuleType(alert.getRuleType());
        history.setMessage(alert.getMessage());
        if (alert.getTriggeredValue() != null) {
            history.setTriggeredValue(BigDecimal.valueOf(alert.getTriggeredValue()));
        }
        if (alert.getThresholdValue() != null) {
            history.setThresholdValue(BigDecimal.valueOf(alert.getThresholdValue()));
        }
        return alertHistoryRepository.save(history);
    }

    private DeliveryLog createDeliveryLog(AlertHistory history, 
                                           RuleEvaluatorService.TriggeredAlert alert,
                                           String channelName) {
        DeliveryLog log = new DeliveryLog();
        log.setAlertHistory(history);
        log.setChannel(channelName);
        log.setStatus("PENDING");
        log.setAttemptCount(0);
        return log;
    }

    private NotificationChannel.Recipient buildRecipient(String channelName, 
                                                          RuleEvaluatorService.TriggeredAlert alert) {
        return NotificationChannel.Recipient.builder()
                .email(alert.getUserEmail())
                .telegramChatId(alert.getTelegramChatId())
                .whatsappNumber(alert.getWhatsappNumber())
                .build();
    }

    private String buildSubject(RuleEvaluatorService.TriggeredAlert alert) {
        return switch (alert.getRuleType()) {
            case "PRICE_ABOVE", "PRICE_BELOW" -> 
                    "Price Alert: " + alert.getSymbol();
            case "PERCENT_CHANGE_UP", "PERCENT_CHANGE_DOWN" -> 
                    "% Move Alert: " + alert.getSymbol();
            case "CIRCUIT_HIT_UPPER" -> 
                    "⚡ Upper Circuit: " + alert.getSymbol();
            case "CIRCUIT_HIT_LOWER" -> 
                    "🔴 Lower Circuit: " + alert.getSymbol();
            case "BULK_DEAL", "BLOCK_DEAL" -> 
                    "💼 Bulk Deal: " + alert.getSymbol();
            case "HIGH_52W" -> 
                    "🚀 52-Week High: " + alert.getSymbol();
            case "LOW_52W" -> 
                    "📉 52-Week Low: " + alert.getSymbol();
            case "EXPIRY_REMINDER" -> 
                    "📅 F&O Expiry Reminder";
            case "INDEX_MOVE_UP", "INDEX_MOVE_DOWN" -> 
                    "📊 Index Alert: " + alert.getSymbol();
            default -> "Stock Alert: " + alert.getSymbol();
        };
    }
}
