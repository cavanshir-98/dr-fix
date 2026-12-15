package tech.masterfix.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.masterfix.dto.AdminJobRequest;
import tech.masterfix.dto.BookingResponse;
import tech.masterfix.dto.JobResponse;
import tech.masterfix.model.Booking;
import tech.masterfix.model.BookingStatus;
import tech.masterfix.model.JobEvent;
import tech.masterfix.model.JobEventType;
import tech.masterfix.repository.BookingRepository;
import tech.masterfix.repository.JobEventRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Creates jobs that don't come from the website booking form:
 * - entered manually by the manager
 * - delivered by lead platforms / Zapier to the inbound webhook
 */
@Service
public class JobIntakeService {

    private static final Logger log = LoggerFactory.getLogger(JobIntakeService.class);
    private static final Pattern ZIP_IN_TEXT = Pattern.compile("\\b(\\d{5})(?:-\\d{4})?\\b(?!.*\\b\\d{5}\\b)");

    private final BookingRepository bookingRepository;
    private final JobEventRepository jobEventRepository;
    private final JobService jobService;
    private final BookingService bookingService;
    private final BookingNotificationService bookingNotificationService;

    public JobIntakeService(BookingRepository bookingRepository,
                            JobEventRepository jobEventRepository,
                            JobService jobService,
                            BookingService bookingService,
                            BookingNotificationService bookingNotificationService) {
        this.bookingRepository = bookingRepository;
        this.jobEventRepository = jobEventRepository;
        this.jobService = jobService;
        this.bookingService = bookingService;
        this.bookingNotificationService = bookingNotificationService;
    }

    // ------------------------------------------------------------------
    // Manual (manager)
    // ------------------------------------------------------------------

    @Transactional
    public JobResponse createManual(AdminJobRequest r, String admin) {
        Booking b = new Booking();
        b.setFullName(orDefault(r.fullName(), "Customer"));
        b.setPhone(r.phone().trim());
        b.setEmail(orDefault(r.email(), "-"));
        b.setAddress(orDefault(r.address(), "-"));
        b.setCity(orDefault(r.city(), "-"));
        b.setState(orDefault(r.state(), "-"));
        b.setZipCode(ZipGeoService.normalizeZip(r.zipCode()));
        b.setApplianceType(r.applianceType().trim());
        b.setDescription(orDefault(r.description(), "-"));
        b.setPreferredDate(r.preferredDate());
        b.setPreferredTime(r.preferredTime());
        b.setStatus(BookingStatus.CONFIRMED);
        b.setSource(normalizeSource(orDefault(r.source(), "phone")));
        Booking saved = bookingRepository.save(b);
        jobEventRepository.save(new JobEvent(saved, null, JobEventType.CREATED,
                "Added manually · " + saved.getSource(), admin));

        if (r.technicianId() != null) {
            return jobService.assign(saved.getId(), r.technicianId(), admin);
        }
        return jobService.listJobs("all").stream()
                .filter(j -> j.id().equals(saved.getId())).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------
    // Inbound webhook (lead platforms, Zapier, Make, ...)
    // ------------------------------------------------------------------

    public record IntakeResult(Long jobId, String confirmationCode, boolean duplicate) {}

    /**
     * Accepts a flat or nested JSON lead and maps common field names
     * (name / customer_name / first_name+last_name, phone / phone_number, zip / postal_code, ...).
     */
    @Transactional
    public IntakeResult ingestLead(Map<String, Object> payload, String sourceParam) {
        boolean googleLeadForm = payload.get("user_column_data") instanceof List<?>;
        if (googleLeadForm && Boolean.parseBoolean(String.valueOf(payload.get("is_test")))) {
            log.info("Google Ads lead form test delivery received (not saved)");
            return new IntakeResult(null, null, false);
        }
        Map<String, String> f = flatten(googleLeadForm ? unpackGoogleLeadForm(payload) : payload);

        String source = normalizeSource(firstNonBlank(sourceParam, pick(f, "source", "lead_source", "platform"),
                googleLeadForm ? "google-ads" : null, "lead"));
        String externalId = pick(f, "external_id", "lead_id", "leadid", "request_id");
        if (externalId == null && payload.get("id") != null && !(payload.get("id") instanceof Map)) {
            externalId = String.valueOf(payload.get("id")).trim();   // only a top-level "id"
        }

        if (externalId != null) {
            Optional<Booking> existing = bookingRepository.findFirstBySourceAndExternalId(source, externalId);
            if (existing.isPresent()) {
                Booking b = existing.get();
                return new IntakeResult(b.getId(), code(b), true);
            }
        }

        String name = pick(f, "full_name", "fullname", "name", "customer_name", "customer_full_name", "contact_name");
        if (name == null) {
            String first = pick(f, "first_name", "firstname", "customer_first_name");
            String last = pick(f, "last_name", "lastname", "customer_last_name");
            name = (Objects.toString(first, "") + " " + Objects.toString(last, "")).trim();
        }
        String phone = pick(f, "phone", "phone_number", "phonenumber", "customer_phone", "mobile", "contact_phone", "tel");
        String email = pick(f, "email", "email_address", "customer_email", "contact_email");
        String address = pick(f, "address", "street", "street_address", "address1", "address_line1", "location_address");
        String city = pick(f, "city", "town", "location_city");
        String state = pick(f, "state", "state_code", "region", "province", "location_state");
        String zip = pick(f, "zip", "zip_code", "zipcode", "postal_code", "postalcode", "postcode", "location_zip");
        String appliance = pick(f, "appliance", "appliance_type", "service", "service_type", "category", "job_type", "category_name");
        String description = pick(f, "description", "details", "message", "notes", "comments", "problem", "job_description");
        String date = pick(f, "preferred_date", "date", "service_date");
        String time = pick(f, "preferred_time", "time", "service_time");

        if (zip == null && address != null) zip = extractZip(address);
        String normalizedZip = ZipGeoService.normalizeZip(zip);

        if (isBlank(phone) && isBlank(email)) {
            throw new IllegalArgumentException("Lead must contain a phone or email");
        }
        if (normalizedZip == null) {
            throw new IllegalArgumentException("Lead must contain a 5-digit US ZIP code");
        }

        Booking b = new Booking();
        b.setFullName(orDefault(name, "Customer"));
        b.setPhone(orDefault(phone, "-"));
        b.setEmail(orDefault(email, "-"));
        b.setAddress(orDefault(address, "-"));
        b.setCity(orDefault(city, "-"));
        b.setState(orDefault(state, "-"));
        b.setZipCode(normalizedZip);
        b.setApplianceType(truncate(orDefault(appliance, "Appliance repair"), 120));
        b.setDescription(truncate(orDefault(description, "-"), 1000));
        b.setPreferredDate(parseDate(date));
        b.setPreferredTime(parseTime(time));
        b.setStatus(BookingStatus.CONFIRMED);
        b.setSource(source);
        b.setExternalId(externalId != null ? truncate(externalId, 120) : null);
        b.setSourceDetail(leadDetail(f, googleLeadForm));

        Booking saved = bookingRepository.save(b);
        jobEventRepository.save(new JobEvent(saved, null, JobEventType.CREATED,
                "Lead · " + source + " · " + saved.getApplianceType() + " · " + normalizedZip, source));

        try {
            BookingResponse response = bookingService.toResponse(saved);
            bookingNotificationService.notifyOwner(response);
        } catch (Exception e) {
            log.warn("Lead {} saved but owner notification failed: {}", saved.getId(), e.getMessage());
        }
        log.info("Inbound lead from {} saved as job {}", source, saved.getId());
        return new IntakeResult(saved.getId(), code(saved), false);
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    /** Flattens nested maps: {"customer":{"phone":"1"}} -> customer_phone=1 and phone=1 (if not already set). */
    @SuppressWarnings("unchecked")
    static Map<String, String> flatten(Map<String, Object> payload) {
        Map<String, String> out = new LinkedHashMap<>();
        Deque<Map.Entry<String, Object>> stack = new ArrayDeque<>();
        payload.forEach((k, v) -> stack.add(Map.entry(k, v == null ? "" : v)));
        while (!stack.isEmpty()) {
            Map.Entry<String, Object> e = stack.poll();
            String key = e.getKey().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
            Object value = e.getValue();
            if (value instanceof Map<?, ?> map) {
                ((Map<String, Object>) map).forEach((k, v) -> {
                    String child = k.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
                    stack.add(Map.entry(key + "_" + child, v == null ? "" : v));
                    stack.add(Map.entry(child, v == null ? "" : v));   // also expose the short name
                });
            } else if (!(value instanceof Collection<?>)) {
                String text = String.valueOf(value).trim();
                if (!text.isEmpty()) out.putIfAbsent(key, text);
            }
        }
        return out;
    }

    private static String pick(Map<String, String> f, String... keys) {
        for (String k : keys) {
            String v = f.get(k);
            if (!isBlank(v)) return v.trim();
        }
        return null;
    }

    static String extractZip(String text) {
        Matcher m = ZIP_IN_TEXT.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    static String normalizeSource(String source) {
        return ChannelAttribution.normalize(source);
    }

    /**
     * Google Ads lead form webhook format:
     * {"lead_id":"..","google_key":"..","form_id":1,"campaign_id":2,"gcl_id":"..","is_test":false,
     *  "user_column_data":[{"column_id":"FULL_NAME","string_value":"Jane"}, {"column_name":"Which appliance?","string_value":"Fridge"}]}
     */
    @SuppressWarnings("unchecked")
    static Map<String, Object> unpackGoogleLeadForm(Map<String, Object> payload) {
        Map<String, Object> out = new LinkedHashMap<>();
        payload.forEach((k, v) -> { if (!"user_column_data".equals(k) && !"google_key".equals(k)) out.put(k, v); });
        List<String> customAnswers = new ArrayList<>();
        for (Object item : (List<Object>) payload.get("user_column_data")) {
            if (!(item instanceof Map<?, ?> col)) continue;
            Object value = col.get("string_value");
            if (value == null || String.valueOf(value).isBlank()) continue;
            Object id = col.get("column_id");
            String key = id != null ? String.valueOf(id).toLowerCase(Locale.ROOT) : null;
            if (key != null && !key.startsWith("custom") && !key.startsWith("question")) {
                out.putIfAbsent(key, value);    // full_name, first_name, phone_number, email, postal_code, city, region, street_address
            } else {
                Object question = col.get("column_name");
                customAnswers.add((question != null ? question + ": " : "") + value);
            }
        }
        if (!customAnswers.isEmpty()) {
            out.putIfAbsent("description", String.join("\n", customAnswers));
            // Use the first answer that looks like an appliance as the service type.
            customAnswers.stream()
                    .filter(a -> a.toLowerCase(Locale.ROOT).matches(".*(appliance|fridge|refrigerator|washer|dryer|oven|dishwasher|range|freezer|microwave|stove|cooktop|ice).*"))
                    .findFirst()
                    .ifPresent(a -> out.putIfAbsent("service", a.contains(": ") ? a.substring(a.indexOf(": ") + 2) : a));
        }
        return out;
    }

    private static String leadDetail(Map<String, String> f, boolean googleLeadForm) {
        String explicit = pick(f, "source_detail");
        if (explicit != null) return truncate(explicit, 255);
        List<String> parts = new ArrayList<>();
        if (googleLeadForm) parts.add("Google Ads lead form");
        String campaign = pick(f, "campaign_name", "campaign", "utm_campaign", "campaign_id");
        String form = pick(f, "form_name", "form_id");
        String ad = pick(f, "ad_name", "adgroup_name", "adgroup_id");
        if (campaign != null) parts.add("campaign " + campaign);
        if (form != null) parts.add("form " + form);
        if (ad != null) parts.add("ad " + ad);
        String d = String.join(" · ", parts);
        return d.isEmpty() ? null : truncate(d, 255);
    }

    private static LocalDate parseDate(String v) {
        if (isBlank(v)) return null;
        try { return LocalDate.parse(v.length() >= 10 ? v.substring(0, 10) : v); } catch (Exception e) { return null; }
    }

    private static LocalTime parseTime(String v) {
        if (isBlank(v)) return null;
        try { return LocalTime.parse(v.length() >= 5 ? v.substring(0, 5) : v); } catch (Exception e) { return null; }
    }

    private static String code(Booking b) {
        return String.format("DF-%06d", b.getId());
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (!isBlank(v)) return v;
        return null;
    }

    private static boolean isBlank(String v) {
        return v == null || v.isBlank();
    }

    private static String orDefault(String v, String def) {
        return isBlank(v) ? def : v.trim();
    }

    private static String truncate(String v, int max) {
        return v.length() <= max ? v : v.substring(0, max);
    }
}
