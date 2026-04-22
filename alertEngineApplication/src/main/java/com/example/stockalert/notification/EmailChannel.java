package com.example.stockalert.notification;

import com.sendgrid.Method;
import com.sendgrid.Request;
import com.sendgrid.Response;
import com.sendgrid.SendGrid;
import com.sendgrid.helpers.mail.Mail;
import com.sendgrid.helpers.mail.objects.Content;
import com.sendgrid.helpers.mail.objects.Email;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;

/**
 * EmailChannel — sends HTML emails via SendGrid.
 * Free tier: 100 emails/day.
 *
 * Register at https://sendgrid.com/free/
 * Set SENDGRID_API_KEY in .env
 */
@Slf4j
@Component("email")
public class EmailChannel implements NotificationChannel {

    private final SendGrid sendGrid;
    private final String fromEmail;
    private final String fromName;

    public EmailChannel(
            @Value("${notification.sendgrid.api-key}") String apiKey,
            @Value("${notification.sendgrid.from-email}") String fromEmail,
            @Value("${notification.sendgrid.from-name}") String fromName
    ) {
        this.sendGrid = new SendGrid(apiKey);
        this.fromEmail = fromEmail;
        this.fromName = fromName;
    }

    @Override
    public String send(Recipient recipient, NotificationPayload payload) {
        if (recipient.getEmail() == null || recipient.getEmail().isBlank()) {
            throw new IllegalArgumentException("No email address for recipient");
        }

        Email from = new Email(fromEmail, fromName);
        Email to = new Email(recipient.getEmail());

        Content htmlContent = new Content("text/html", payload.toHtml());
        Content textContent = new Content("text/plain", payload.getBody());

        Mail mail = new Mail(from, payload.getSubject(), to, textContent);
        mail.addContent(htmlContent);

        // Add custom tracking header
        mail.addHeader("X-Alert-Symbol", payload.getSymbol());
        mail.addHeader("X-Alert-Type", payload.getRuleType());

        Request request = new Request();
        try {
            request.setMethod(Method.POST);
            request.setEndpoint("mail/send");
            request.setBody(mail.build());

            Response response = sendGrid.api(request);

            if (response.getStatusCode() >= 200 && response.getStatusCode() < 300) {
                String messageId = extractMessageId(response);
                log.info("Email sent to {} | status={} | msgId={}", 
                        recipient.getEmail(), response.getStatusCode(), messageId);
                return messageId;
            } else {
                throw new RuntimeException("SendGrid returned status " + response.getStatusCode() 
                        + ": " + response.getBody());
            }

        } catch (IOException e) {
            throw new RuntimeException("SendGrid API error: " + e.getMessage(), e);
        }
    }

    private String extractMessageId(Response response) {
        // SendGrid returns message ID in X-Message-Id header
        Map<String, String> headers = response.getHeaders();
        if (headers != null) {
            return headers.getOrDefault("x-message-id", "unknown");
        }
        return "unknown";
    }
}
