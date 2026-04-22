package com.example.stockalert.notification;

import com.twilio.Twilio;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * WhatsAppChannel — sends WhatsApp messages via Twilio sandbox.
 *
 * Setup (free sandbox):
 *   1. Sign up at https://www.twilio.com/try-twilio
 *   2. Go to Messaging → Try it Out → Send a WhatsApp message
 *   3. Join sandbox: send "join <sandbox-code>" to +14155238886
 *   4. Set TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_WHATSAPP_FROM in .env
 *
 * NOTE: Sandbox has a 24-hour session window. User must message the sandbox
 * within 24 hours before you can send them a message.
 *
 * Production: upgrade to Twilio paid and use approved message templates.
 */
@Slf4j
@Component("whatsapp")
public class WhatsAppChannel implements NotificationChannel {

    private final String whatsappFrom;

    public WhatsAppChannel(
            @Value("${notification.twilio.account-sid}") String accountSid,
            @Value("${notification.twilio.auth-token}") String authToken,
            @Value("${notification.twilio.whatsapp-from}") String whatsappFrom
    ) {
        Twilio.init(accountSid, authToken);
        this.whatsappFrom = whatsappFrom; // e.g. "whatsapp:+14155238886"
    }

    @Override
    public String send(Recipient recipient, NotificationPayload payload) {
        if (recipient.getWhatsappNumber() == null || recipient.getWhatsappNumber().isBlank()) {
            throw new IllegalArgumentException("No WhatsApp number for recipient");
        }

        // Format "whatsapp:+919876543210"
        String toNumber = recipient.getWhatsappNumber().startsWith("whatsapp:")
                ? recipient.getWhatsappNumber()
                : "whatsapp:" + recipient.getWhatsappNumber();

        String messageBody = formatWhatsAppMessage(payload);

        try {
            Message message = Message.creator(
                    new PhoneNumber(toNumber),
                    new PhoneNumber(whatsappFrom),
                    messageBody
            ).create();

            log.info("WhatsApp message sent to {} | sid={} | status={}",
                    toNumber, message.getSid(), message.getStatus());

            return message.getSid();

        } catch (Exception e) {
            throw new RuntimeException("Twilio WhatsApp send failed: " + e.getMessage(), e);
        }
    }

    private String formatWhatsAppMessage(NotificationPayload payload) {
        // WhatsApp supports bold with *text* and italic with _text_
        return """
                *%s*
                
                %s
                
                _India Stock Alert Engine_
                """.formatted(payload.getSubject(), payload.getBody());
    }
}
