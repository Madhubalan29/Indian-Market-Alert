package com.example.stockalert.notification;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class NotificationPayload {
    private String subject;
    private String body;
    private String symbol;
    private String ruleType;
    private Instant triggeredAt;

    /**
     * Format body as HTML for email.
     */
    public String toHtml() {
        String emoji = getEmojiForRuleType(ruleType);
        return """
                <div style="font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; max-width: 600px; margin: 0 auto; padding: 24px;">
                  <div style="background: #1a1a2e; color: #eee; padding: 16px 24px; border-radius: 8px 8px 0 0;">
                    <h2 style="margin: 0; font-size: 20px;">%s Stock Alert Engine</h2>
                    <p style="margin: 4px 0 0; font-size: 13px; opacity: 0.7;">India Stock Market Alerts</p>
                  </div>
                  <div style="background: #f8f9fa; border: 1px solid #e9ecef; border-top: none; padding: 24px; border-radius: 0 0 8px 8px;">
                    <div style="background: white; padding: 20px; border-radius: 6px; border-left: 4px solid #4CAF50; margin-bottom: 16px;">
                      <h3 style="margin: 0 0 8px; color: #1a1a2e;">%s %s</h3>
                      <p style="margin: 0; color: #555; line-height: 1.6;">%s</p>
                    </div>
                    <p style="font-size: 12px; color: #999; margin: 0; text-align: center;">
                      Alert triggered at %s IST &bull; India Stock Alert Engine
                    </p>
                  </div>
                </div>
                """.formatted(
                emoji,
                emoji, subject,
                body.replace("\n", "<br>"),
                triggeredAt != null ? triggeredAt.toString() : "just now"
        );
    }

    /**
     * Format as plain text for Telegram/WhatsApp.
     */
    public String toPlainText() {
        return "*" + subject + "*\n\n" + body + "\n\n_India Stock Alert Engine_";
    }

    private String getEmojiForRuleType(String ruleType) {
        if (ruleType == null) return "📊";
        return switch (ruleType) {
            case "PRICE_ABOVE", "PERCENT_CHANGE_UP", "INDEX_MOVE_UP" -> "📈";
            case "PRICE_BELOW", "PERCENT_CHANGE_DOWN", "INDEX_MOVE_DOWN", "LOW_52W" -> "📉";
            case "CIRCUIT_HIT_UPPER" -> "⚡";
            case "CIRCUIT_HIT_LOWER" -> "🔴";
            case "BULK_DEAL", "BLOCK_DEAL" -> "💼";
            case "HIGH_52W" -> "🚀";
            case "EXPIRY_REMINDER" -> "📅";
            default -> "📊";
        };
    }
}
