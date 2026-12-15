package tech.masterfix.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tech.masterfix.repository.BookingRepository;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pulls Google Local Services Ads ("Google Guaranteed") leads through the Google Ads API (REST)
 * and turns new ones into open jobs (source = google-lsa).
 *
 * LSA leads contain name / phone / lead type but NO address or ZIP, so every LSA account is
 * configured with the ZIP of its service area:  GOOGLE_LSA_ACCOUNTS=1234567890:19114,9876543210:32653
 * A 5-digit ZIP found in the customer's message wins over that default.
 */
@Service
public class GoogleLsaLeadSync {

    private static final Logger log = LoggerFactory.getLogger(GoogleLsaLeadSync.class);
    public static final String SOURCE = "google-lsa";
    private static final Set<String> SKIP_STATUSES = Set.of("DECLINED", "CONSUMER_DECLINED", "EXPIRED", "WIPED_OUT", "DISABLED");
    private static final Pattern ZIP = Pattern.compile("\\b(\\d{5})(?:-\\d{4})?\\b");
    private static final Pattern APPLIANCE = Pattern.compile(
            "(refrigerator|fridge|freezer|washer|washing machine|dryer|dishwasher|oven|range|stove|cooktop|microwave|ice maker|ice machine|garbage disposal|vent hood)",
            Pattern.CASE_INSENSITIVE);

    public record Account(String customerId, String defaultZip) {}

    public record Status(boolean configured, List<String> missing, List<Account> accounts,
                         LocalDateTime lastRunAt, String lastError, int lastImported, int totalImported) {}

    private final JobIntakeService jobIntakeService;
    private final BookingRepository bookingRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    private final String developerToken;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final String loginCustomerId;
    private final String apiVersion;
    private final List<Account> accounts;

    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.EPOCH;

    private volatile LocalDateTime lastRunAt;
    private volatile String lastError;
    private volatile int lastImported;
    private volatile int totalImported;

    public GoogleLsaLeadSync(JobIntakeService jobIntakeService,
                             BookingRepository bookingRepository,
                             ObjectMapper objectMapper,
                             @Value("${google.ads.developer-token:}") String developerToken,
                             @Value("${google.ads.client-id:}") String clientId,
                             @Value("${google.ads.client-secret:}") String clientSecret,
                             @Value("${google.ads.refresh-token:}") String refreshToken,
                             @Value("${google.ads.login-customer-id:}") String loginCustomerId,
                             @Value("${google.ads.api-version:v26}") String apiVersion,
                             @Value("${google.lsa.accounts:}") String accountsSpec) {
        this.jobIntakeService = jobIntakeService;
        this.bookingRepository = bookingRepository;
        this.objectMapper = objectMapper;
        this.developerToken = developerToken.trim();
        this.clientId = clientId.trim();
        this.clientSecret = clientSecret.trim();
        this.refreshToken = refreshToken.trim();
        this.loginCustomerId = digits(loginCustomerId);
        this.apiVersion = apiVersion.trim();
        this.accounts = parseAccounts(accountsSpec);
    }

    static List<Account> parseAccounts(String spec) {
        List<Account> out = new ArrayList<>();
        if (spec == null) return out;
        for (String part : spec.split("[,;\\s]+")) {
            if (part.isBlank()) continue;
            String[] kv = part.split(":");
            String cid = digits(kv[0]);
            String zip = kv.length > 1 ? ZipGeoService.normalizeZip(kv[1]) : null;
            if (!cid.isEmpty()) out.add(new Account(cid, zip));
        }
        return out;
    }

    private List<String> missingSettings() {
        List<String> missing = new ArrayList<>();
        if (developerToken.isEmpty()) missing.add("GOOGLE_ADS_DEVELOPER_TOKEN");
        if (clientId.isEmpty()) missing.add("GOOGLE_ADS_CLIENT_ID");
        if (clientSecret.isEmpty()) missing.add("GOOGLE_ADS_CLIENT_SECRET");
        if (refreshToken.isEmpty()) missing.add("GOOGLE_ADS_REFRESH_TOKEN");
        if (accounts.isEmpty()) missing.add("GOOGLE_LSA_ACCOUNTS");
        return missing;
    }

    public Status status() {
        List<String> missing = missingSettings();
        return new Status(missing.isEmpty(), missing, accounts, lastRunAt, lastError, lastImported, totalImported);
    }

    @Scheduled(initialDelayString = "${google.lsa.initial-delay-ms:60000}", fixedDelayString = "${google.lsa.poll-ms:300000}")
    public void scheduledSync() {
        if (!missingSettings().isEmpty()) return;
        syncNow();
    }

    /** Runs one sync over all configured LSA accounts. Returns the number of new jobs. */
    public synchronized int syncNow() {
        List<String> missing = missingSettings();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Google LSA is not configured. Missing: " + String.join(", ", missing));
        }
        int imported = 0;
        List<String> errors = new ArrayList<>();
        for (Account account : accounts) {
            try {
                imported += syncAccount(account);
            } catch (Exception e) {
                String msg = "account " + account.customerId() + ": " + e.getMessage();
                errors.add(msg);
                log.warn("Google LSA sync failed for {}", msg);
            }
        }
        lastRunAt = LocalDateTime.now();
        lastImported = imported;
        totalImported += imported;
        lastError = errors.isEmpty() ? null : String.join(" | ", errors);
        if (imported > 0) log.info("Google LSA sync imported {} new lead(s)", imported);
        return imported;
    }

    private int syncAccount(Account account) throws Exception {
        String query = """
                SELECT local_services_lead.id, local_services_lead.resource_name, local_services_lead.lead_type,
                       local_services_lead.lead_status, local_services_lead.category_id, local_services_lead.service_id,
                       local_services_lead.contact_details, local_services_lead.creation_date_time
                FROM local_services_lead
                ORDER BY local_services_lead.creation_date_time DESC
                LIMIT 200""";
        int imported = 0;
        for (JsonNode row : search(account.customerId(), query)) {
            JsonNode lead = row.path("localServicesLead");
            String id = lead.path("id").asText("");
            String status = lead.path("leadStatus").asText("");
            if (id.isEmpty() || SKIP_STATUSES.contains(status)) continue;
            if (bookingRepository.findFirstBySourceAndExternalId(SOURCE, id).isPresent()) continue;

            String messages = consumerMessages(account.customerId(), lead.path("resourceName").asText(""));
            Map<String, Object> payload = toPayload(account, lead, messages);
            try {
                JobIntakeService.IntakeResult result = jobIntakeService.ingestLead(payload, SOURCE);
                if (!result.duplicate() && result.jobId() != null) imported++;
            } catch (IllegalArgumentException e) {
                log.warn("Google LSA lead {} skipped: {}", id, e.getMessage());
            }
        }
        return imported;
    }

    /** Builds the generic lead payload understood by JobIntakeService. */
    static Map<String, Object> toPayload(Account account, JsonNode lead, String messages) {
        JsonNode contact = lead.path("contactDetails");
        String phone = contact.path("phoneNumber").asText("");
        String ext = contact.path("phoneNumberExtension").asText("");
        if (!ext.isEmpty()) phone = phone + " ext " + ext;
        String leadType = lead.path("leadType").asText("UNKNOWN");

        String zip = null;
        if (messages != null) {
            Matcher m = ZIP.matcher(messages);
            if (m.find()) zip = m.group(1);
        }
        if (zip == null) zip = account.defaultZip();

        String appliance = "Appliance repair";
        if (messages != null) {
            Matcher m = APPLIANCE.matcher(messages);
            if (m.find()) appliance = capitalize(m.group(1));
        }

        StringBuilder description = new StringBuilder("Google Local Services ").append(leadType.replace('_', ' ').toLowerCase());
        if (messages != null && !messages.isBlank()) description.append(": ").append(messages);
        if (phone.isEmpty()) description.append(" — no phone shared, reply in the Google LSA inbox");

        Map<String, Object> p = new LinkedHashMap<>();
        p.put("lead_id", lead.path("id").asText());
        p.put("name", contact.path("consumerName").asText(""));
        p.put("phone", phone.isEmpty() ? "-" : phone);
        if (zip != null) p.put("zip", zip);
        p.put("service", appliance);
        p.put("description", description.toString());
        p.put("source_detail", "Google LSA · " + leadType + " · status " + lead.path("leadStatus").asText("")
                + " · account " + account.customerId());
        return p;
    }

    private String consumerMessages(String customerId, String leadResourceName) {
        if (leadResourceName.isEmpty()) return null;
        String query = "SELECT local_services_lead_conversation.participant_type, "
                + "local_services_lead_conversation.message_details.text, "
                + "local_services_lead_conversation.event_date_time "
                + "FROM local_services_lead_conversation "
                + "WHERE local_services_lead_conversation.lead = '" + leadResourceName.replace("'", "") + "'";
        try {
            List<String> texts = new ArrayList<>();
            for (JsonNode row : search(customerId, query)) {
                JsonNode c = row.path("localServicesLeadConversation");
                String text = c.path("messageDetails").path("text").asText("");
                if (!text.isBlank() && "CONSUMER".equals(c.path("participantType").asText())) texts.add(text.trim());
            }
            return texts.isEmpty() ? null : String.join("\n", texts);
        } catch (Exception e) {
            log.debug("No conversation for {}: {}", leadResourceName, e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------------ HTTP

    private List<JsonNode> search(String customerId, String query) throws Exception {
        List<JsonNode> rows = new ArrayList<>();
        String pageToken = null;
        do {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("query", query);
            if (pageToken != null) body.put("pageToken", pageToken);

            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(
                            "https://googleads.googleapis.com/" + apiVersion + "/customers/" + customerId + "/googleAds:search"))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + accessToken())
                    .header("developer-token", developerToken)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
            if (!loginCustomerId.isEmpty()) req.header("login-customer-id", loginCustomerId);

            HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                throw new IllegalStateException("Google Ads API HTTP " + res.statusCode() + ": " + shortError(res.body()));
            }
            JsonNode json = objectMapper.readTree(res.body());
            json.path("results").forEach(rows::add);
            pageToken = json.path("nextPageToken").asText(null);
            if (pageToken != null && pageToken.isBlank()) pageToken = null;
        } while (pageToken != null);
        return rows;
    }

    private synchronized String accessToken() throws Exception {
        if (accessToken != null && Instant.now().isBefore(accessTokenExpiresAt.minusSeconds(60))) return accessToken;
        String form = "grant_type=refresh_token"
                + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8)
                + "&refresh_token=" + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://oauth2.googleapis.com/token"))
                .timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            throw new IllegalStateException("Google OAuth token refresh failed (HTTP " + res.statusCode() + "): " + shortError(res.body()));
        }
        JsonNode json = objectMapper.readTree(res.body());
        accessToken = json.path("access_token").asText();
        accessTokenExpiresAt = Instant.now().plusSeconds(json.path("expires_in").asLong(3600));
        return accessToken;
    }

    private String shortError(String body) {
        try {
            JsonNode n = objectMapper.readTree(body);
            String msg = n.path("error").path("message").asText(null);
            if (msg == null) msg = n.path("error_description").asText(null);
            if (msg == null) msg = n.path("error").asText(null);
            if (msg != null) return msg;
        } catch (Exception ignored) { }
        return body.length() > 300 ? body.substring(0, 300) : body;
    }

    private static String digits(String v) {
        return v == null ? "" : v.replaceAll("\\D", "");
    }

    private static String capitalize(String v) {
        String s = v.toLowerCase(Locale.ROOT);
        if (s.equals("fridge")) return "Refrigerator";
        if (s.equals("washing machine")) return "Washer";
        if (s.equals("stove")) return "Range";
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
