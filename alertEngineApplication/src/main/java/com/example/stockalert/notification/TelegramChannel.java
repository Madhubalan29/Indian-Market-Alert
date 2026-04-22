package com.example.stockalert.notification;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.Map;

/**
 * TelegramChannel — sends messages via Telegram Bot API.
 * Completely FREE — no paid plan needed.
 *
 * Setup:
 *   1. Message @BotFather on Telegram → /newbot
 *   2. Copy the token → TELEGRAM_BOT_TOKEN in .env
 *   3. User must /start your bot to get their chat_id
 *
 * To get a user's chat_id:
 *   GET https://api.telegram.org/bot{TOKEN}/getUpdates
 */
@Slf4j
@Component("telegram")
public class TelegramChannel implements NotificationChannel {

    private final WebClient webClient;
    private final String botToken;

    public TelegramChannel(
            @Value("${notification.telegram.api-url}") String apiUrl,
            @Value("${notification.telegram.bot-token}") String botToken
    ) {
        this.botToken = botToken;
        this.webClient = WebClient.builder()
                .baseUrl(apiUrl)
                .build();
    }

    @Override
    public String send(Recipient recipient, NotificationPayload payload) {
        if (recipient.getTelegramChatId() == null || recipient.getTelegramChatId().isBlank()) {
            throw new IllegalArgumentException("No Telegram chat ID for recipient");
        }

        String text = formatTelegramMessage(payload);

        // Telegram sendMessage payload
        Map<String, Object> body = Map.of(
                "chat_id", recipient.getTelegramChatId(),
                "text", text,
                "parse_mode", "Markdown",
                "disable_web_page_preview", true
        );

        try {
            Map<?, ?> response = webClient.post()
                    .uri("/bot{token}/sendMessage", botToken)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(Map.class)
                    .block();

            if (response != null && Boolean.TRUE.equals(response.get("ok"))) {
                // Extract message_id from response
                @SuppressWarnings("unchecked")
                Map<String, Object> result = (Map<String, Object>) response.get("result");
                String messageId = result != null ? String.valueOf(result.get("message_id")) : "unknown";
                log.info("Telegram message sent to chatId={} | messageId={}", 
                        recipient.getTelegramChatId(), messageId);
                return messageId;
            } else {
                throw new RuntimeException("Telegram API returned not-ok: " + response);
            }

        } catch (Exception e) {
            throw new RuntimeException("Telegram send failed: " + e.getMessage(), e);
        }
    }

    private String formatTelegramMessage(NotificationPayload payload) {
        return """
                %s
                
                %s
                
                _%s_
                """.formatted(
                "*" + escapeMarkdown(payload.getSubject()) + "*",
                escapeMarkdown(payload.getBody()),
                "India Stock Alert Engine • " + 
                (payload.getTriggeredAt() != null ? payload.getTriggeredAt().toString() : "just now")
        );
    }

    /**
     * Escape special Markdown characters for Telegram's MarkdownV1 mode.
     * MarkdownV1 only needs _ * ` [ escaped.
     */
    private String escapeMarkdown(String text) {
        if (text == null) return "";
        // In Markdown mode, only bold/italic/code markers need escaping
        // We'll keep asterisks for bold but escape underscores in non-bold text
        return text.replace("[", "\\[");
    }
}
