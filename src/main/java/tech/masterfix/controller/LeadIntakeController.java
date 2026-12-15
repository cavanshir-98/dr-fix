package tech.masterfix.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tech.masterfix.dto.ApiResponse;
import tech.masterfix.service.JobIntakeService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

/**
 * Webhook for lead platforms / Zapier / Make:
 *   POST /api/leads/inbound?source=thumbtack
 *   Header: X-Api-Key: <LEADS_API_KEY>   (or ?key=... when the platform only lets you set a URL)
 *   Body: JSON with name, phone, email, address, city, state, zip, service, description, lead_id ...
 */
@RestController
@RequestMapping("/api/leads")
public class LeadIntakeController {

    private final JobIntakeService jobIntakeService;
    private final String apiKey;

    public LeadIntakeController(JobIntakeService jobIntakeService,
                                @Value("${leads.inbound.api-key:}") String apiKey) {
        this.jobIntakeService = jobIntakeService;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    @PostMapping("/inbound")
    public ResponseEntity<ApiResponse<JobIntakeService.IntakeResult>> inbound(
            @RequestHeader(value = "X-Api-Key", required = false) String headerKey,
            @RequestParam(value = "key", required = false) String queryKey,
            @RequestParam(value = "source", required = false) String source,
            @RequestBody Map<String, Object> payload) {

        if (apiKey.isEmpty()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error("Lead intake is disabled: set LEADS_API_KEY", null));
        }
        // Google Ads lead forms put the key in the body ("google_key").
        String provided = headerKey != null ? headerKey
                : queryKey != null ? queryKey
                : payload.get("google_key") != null ? String.valueOf(payload.get("google_key")) : null;
        if (provided == null || !MessageDigest.isEqual(
                provided.trim().getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(ApiResponse.error("Invalid API key", null));
        }

        JobIntakeService.IntakeResult result = jobIntakeService.ingestLead(payload, source);
        String message = result.jobId() == null ? "Test lead received (not saved)"
                : result.duplicate() ? "Duplicate lead ignored" : "Lead received";
        return ResponseEntity.ok(ApiResponse.ok(result, message));
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }
}
