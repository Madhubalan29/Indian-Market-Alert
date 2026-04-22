package com.example.stockalert.controller;

import com.example.stockalert.entity.AlertRule;
import com.example.stockalert.entity.AlertHistory;
import com.example.stockalert.repository.AlertRuleRepository;
import com.example.stockalert.repository.AlertHistoryRepository;
import com.example.stockalert.service.RedisDeduplicator;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API for the React dashboard and external integrations.
 *
 * Endpoints:
 *   GET    /api/rules              — list user's rules
 *   POST   /api/rules              — create rule
 *   PUT    /api/rules/{id}         — update rule
 *   DELETE /api/rules/{id}         — delete rule
 *   GET    /api/history            — alert history
 *   GET    /api/stats              — delivery stats
 *   GET    /api/market/status      — is market open?
 *   GET    /api/health             — health check
 */
@Slf4j
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:3000", "https://your-domain.com"})
@RequiredArgsConstructor
public class AlertController {

    private final AlertRuleRepository alertRuleRepository;
    private final AlertHistoryRepository alertHistoryRepository;
    private final RedisDeduplicator deduplicator;

    // ── DTOs ──────────────────────────────────────────────────────────────────

    @Data
    public static class CreateRuleRequest {
        @NotBlank private String userId;
        @NotBlank private String symbol;
        @NotBlank private String ruleType;
        private BigDecimal thresholdValue;
        private Boolean isRecurring = true;
        private Integer dedupWindowMinutes = 60;
        private String notes;
    }

    @Data
    public static class UpdateRuleRequest {
        private BigDecimal thresholdValue;
        private Boolean isActive;
        private Boolean isRecurring;
        private Integer dedupWindowMinutes;
        private String notes;
    }

    // ── Rules endpoints ───────────────────────────────────────────────────────

    @GetMapping("/rules")
    public ResponseEntity<List<AlertRule>> getRules(@RequestParam String userId) {
        UUID uid = UUID.fromString(userId);
        return ResponseEntity.ok(alertRuleRepository.findByUserIdOrderByCreatedAtDesc(uid));
    }

    @PostMapping("/rules")
    public ResponseEntity<AlertRule> createRule(@Valid @RequestBody CreateRuleRequest req) {
        AlertRule rule = new AlertRule();
        rule.setSymbol(req.getSymbol().toUpperCase());
        rule.setRuleType(req.getRuleType());
        rule.setThresholdValue(req.getThresholdValue());
        rule.setIsRecurring(req.getIsRecurring());
        rule.setDedupWindowMinutes(req.getDedupWindowMinutes());
        rule.setNotes(req.getNotes());

        AlertRule saved = alertRuleRepository.save(rule);
        log.info("Created rule: {} {} {}", saved.getId(), saved.getSymbol(), saved.getRuleType());
        return ResponseEntity.ok(saved);
    }

    @PutMapping("/rules/{id}")
    public ResponseEntity<AlertRule> updateRule(
            @PathVariable UUID id,
            @RequestBody UpdateRuleRequest req) {

        return alertRuleRepository.findById(id)
                .map(rule -> {
                    if (req.getThresholdValue() != null) rule.setThresholdValue(req.getThresholdValue());
                    if (req.getIsActive() != null) rule.setIsActive(req.getIsActive());
                    if (req.getIsRecurring() != null) rule.setIsRecurring(req.getIsRecurring());
                    if (req.getDedupWindowMinutes() != null) rule.setDedupWindowMinutes(req.getDedupWindowMinutes());
                    if (req.getNotes() != null) rule.setNotes(req.getNotes());

                    // If threshold changed, reset dedup so alert fires immediately
                    if (req.getThresholdValue() != null) {
                        deduplicator.resetDedupKey(rule.getUser().getId(), rule.getSymbol(), rule.getRuleType());
                    }

                    return ResponseEntity.ok(alertRuleRepository.save(rule));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/rules/{id}")
    public ResponseEntity<Void> deleteRule(@PathVariable UUID id) {
        alertRuleRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    // ── History endpoints ─────────────────────────────────────────────────────

    @GetMapping("/history")
    public ResponseEntity<List<AlertHistory>> getHistory(
            @RequestParam String userId,
            @RequestParam(defaultValue = "24") int hours) {

        UUID uid = UUID.fromString(userId);
        Instant since = Instant.now().minus(hours, ChronoUnit.HOURS);
        return ResponseEntity.ok(alertHistoryRepository.findRecentByUser(uid, since));
    }

    // ── Stats endpoint ────────────────────────────────────────────────────────

    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getStats(@RequestParam String userId) {
        UUID uid = UUID.fromString(userId);
        Instant since24h = Instant.now().minus(24, ChronoUnit.HOURS);
        Instant since7d = Instant.now().minus(7, ChronoUnit.DAYS);

        long activeRules = alertRuleRepository.findByUserIdOrderByCreatedAtDesc(uid)
                .stream().filter(r -> r.getIsActive()).count();
        long alertsToday = alertHistoryRepository.countAlertsForUserSince(uid, since24h);
        long alertsWeek = alertHistoryRepository.countAlertsForUserSince(uid, since7d);
        long currentHourCount = deduplicator.getCurrentHourAlertCount(uid);

        return ResponseEntity.ok(Map.of(
                "activeRules", activeRules,
                "alertsLast24h", alertsToday,
                "alertsLast7d", alertsWeek,
                "currentHourCount", currentHourCount
        ));
    }

    // ── Market status ─────────────────────────────────────────────────────────

    @GetMapping("/market/status")
    public ResponseEntity<Map<String, Object>> marketStatus() {
        
        ZoneId ist = ZoneId.of("Asia/Kolkata");
        ZonedDateTime now = ZonedDateTime.now(ist);
        DayOfWeek day = now.getDayOfWeek();
        LocalTime time = now.toLocalTime();

        boolean isWeekday = day != DayOfWeek.SATURDAY && day != DayOfWeek.SUNDAY;
        boolean isPreOpen = isWeekday && time.isAfter(LocalTime.of(9, 0)) && time.isBefore(LocalTime.of(9, 15));
        boolean isMarketOpen = isWeekday && time.isAfter(LocalTime.of(9, 15)) && time.isBefore(LocalTime.of(15, 30));

        String session;
        if (isPreOpen) session = "PRE_OPEN";
        else if (isMarketOpen) session = "REGULAR";
        else session = "CLOSED";

        return ResponseEntity.ok(Map.of(
                "isOpen", isMarketOpen,
                "isPreOpen", isPreOpen,
                "session", session,
                "currentTimeIST", now.toString(),
                "nextOpenIST", "09:15 IST Mon-Fri",
                "nextCloseIST", "15:30 IST Mon-Fri"
        ));
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "service", "India Stock Alert Engine"));
    }
}
