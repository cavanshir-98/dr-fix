package tech.masterfix.service;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import tech.masterfix.dto.BookingResponse;

@Service
public class SmsNotificationService {

    private static final Logger log = LoggerFactory.getLogger(SmsNotificationService.class);

    private final RestClient restClient;
    private final String accountSid;
    private final String authToken;
    private final String fromNumber;
    private final String ownerPhone;

    public SmsNotificationService(
            @Value("${twilio.account.sid:}") String accountSid,
            @Value("${twilio.auth.token:}") String authToken,
            @Value("${twilio.from.number:}") String fromNumber,
            @Value("${booking.notification.sms.to:}") String ownerPhone) {
        this.restClient = RestClient.create();
        this.accountSid = accountSid == null ? "" : accountSid.trim();
        this.authToken = authToken == null ? "" : authToken.trim();
        this.fromNumber = fromNumber == null ? "" : fromNumber.trim();
        this.ownerPhone = ownerPhone == null ? "" : ownerPhone.trim();
    }

    @PostConstruct
    void logConfiguration() {
        if (isOwnerSmsConfigured()) {
            log.info("Booking SMS: Twilio -> owner {}", maskPhone(toE164(ownerPhone)));
        } else if (isConfigured()) {
            log.warn("Twilio credentials set but BOOKING_NOTIFICATION_SMS_TO is empty — owner SMS disabled");
        }
    }

    public boolean isConfigured() {
        return !accountSid.isBlank() && !authToken.isBlank() && !fromNumber.isBlank();
    }

    public boolean isOwnerSmsConfigured() {
        return isConfigured() && toE164(ownerPhone) != null;
    }

    public String getOwnerPhoneMasked() {
        String e164 = toE164(ownerPhone);
        return e164 == null ? "" : maskPhone(e164);
    }

    /** Sends new-booking alert to the technician / business phone (not the customer). */
    public boolean notifyOwner(BookingResponse booking) {
        if (!isOwnerSmsConfigured()) {
            return false;
        }

        String to = toE164(ownerPhone);
        String body = BookingMessageFormatter.format(booking);
        return sendSms(to, body, "owner alert for " + booking.getConfirmationCode());
    }

    private boolean sendSms(String to, String body, String logContext) {
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("To", to);
            form.add("From", fromNumber);
            form.add("Body", body);

            restClient.post()
                    .uri("https://api.twilio.com/2010-04-01/Accounts/" + accountSid + "/Messages.json")
                    .headers(headers -> headers.setBasicAuth(accountSid, authToken))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();

            log.info("SMS sent to {} ({})", maskPhone(to), logContext);
            return true;
        } catch (Exception e) {
            log.warn("Failed to send SMS ({}): {}", logContext, e.getMessage());
            return false;
        }
    }

    static String toE164(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }

        String digits = phone.replaceAll("\\D", "");
        if (digits.length() == 10) {
            return "+1" + digits;
        }
        if (digits.length() == 11 && digits.startsWith("1")) {
            return "+" + digits;
        }
        if (digits.length() >= 11) {
            return "+" + digits;
        }

        return null;
    }

    private static String maskPhone(String phone) {
        if (phone == null || phone.length() < 4) {
            return "****";
        }
        return "****" + phone.substring(phone.length() - 4);
    }
}
