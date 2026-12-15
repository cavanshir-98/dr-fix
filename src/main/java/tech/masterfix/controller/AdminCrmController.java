package tech.masterfix.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tech.masterfix.dto.*;
import org.springframework.beans.factory.annotation.Value;
import tech.masterfix.service.GoogleLsaLeadSync;
import tech.masterfix.service.JobIntakeService;
import tech.masterfix.service.JobService;
import tech.masterfix.service.TechnicianService;

import java.util.List;
import java.util.Map;

/** Manager (admin) CRM API: oversee jobs, technicians, money. Secured with ROLE_ADMIN. */
@RestController
@RequestMapping("/api/admin")
public class AdminCrmController {

    private final JobService jobService;
    private final TechnicianService technicianService;
    private final JobIntakeService jobIntakeService;
    private final LeadIntakeController leadIntakeController;
    private final String publicUrl;
    private final GoogleLsaLeadSync googleLsaLeadSync;

    public AdminCrmController(JobService jobService,
                              TechnicianService technicianService,
                              JobIntakeService jobIntakeService,
                              LeadIntakeController leadIntakeController,
                              GoogleLsaLeadSync googleLsaLeadSync,
                              @Value("${app.public.url:}") String publicUrl) {
        this.googleLsaLeadSync = googleLsaLeadSync;
        this.jobService = jobService;
        this.technicianService = technicianService;
        this.jobIntakeService = jobIntakeService;
        this.leadIntakeController = leadIntakeController;
        this.publicUrl = publicUrl;
    }

    @PostMapping("/jobs")
    public ResponseEntity<ApiResponse<JobResponse>> createJob(@Valid @RequestBody AdminJobRequest request,
                                                              Authentication auth) {
        return ok(jobIntakeService.createManual(request, auth.getName()));
    }

    @GetMapping("/google-lsa")
    public ResponseEntity<ApiResponse<GoogleLsaLeadSync.Status>> googleLsaStatus() {
        return ok(googleLsaLeadSync.status());
    }

    @PostMapping("/google-lsa/sync")
    public ResponseEntity<ApiResponse<Map<String, Object>>> googleLsaSync() {
        int imported = googleLsaLeadSync.syncNow();
        GoogleLsaLeadSync.Status s = googleLsaLeadSync.status();
        return ok(Map.of("imported", imported, "error", s.lastError() == null ? "" : s.lastError()));
    }

    /** Info for the "Lead sources" box (never returns the key itself). */
    @GetMapping("/lead-intake")
    public ResponseEntity<ApiResponse<Map<String, Object>>> leadIntake() {
        String base = publicUrl == null || publicUrl.isBlank() ? "" : publicUrl.replaceAll("/+$", "");
        return ok(Map.of(
                "configured", leadIntakeController.isConfigured(),
                "url", base + "/api/leads/inbound"));
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<DashboardResponse>> dashboard() {
        return ok(jobService.dashboard());
    }

    // ---------- Jobs ----------

    @GetMapping("/jobs")
    public ResponseEntity<ApiResponse<List<JobResponse>>> jobs(@RequestParam(required = false) String filter) {
        return ok(jobService.listJobs(filter));
    }

    @GetMapping("/jobs/{id}/history")
    public ResponseEntity<ApiResponse<List<JobEventResponse>>> history(@PathVariable Long id) {
        return ok(jobService.jobHistory(id));
    }

    @GetMapping("/jobs/{id}/suggestions")
    public ResponseEntity<ApiResponse<List<TechnicianSuggestion>>> suggestions(@PathVariable Long id) {
        return ok(jobService.suggestTechnicians(id));
    }

    @PostMapping("/jobs/{id}/assign")
    public ResponseEntity<ApiResponse<JobResponse>> assign(@PathVariable Long id,
                                                           @Valid @RequestBody AssignJobRequest request,
                                                           Authentication auth) {
        return ok(jobService.assign(id, request.technicianId(), auth.getName()));
    }

    @PostMapping("/jobs/{id}/unassign")
    public ResponseEntity<ApiResponse<JobResponse>> unassign(@PathVariable Long id, Authentication auth) {
        return ok(jobService.unassign(id, auth.getName()));
    }

    @PostMapping("/jobs/{id}/cancel")
    public ResponseEntity<ApiResponse<JobResponse>> cancel(@PathVariable Long id,
                                                           @Valid @RequestBody(required = false) NoteRequest request,
                                                           Authentication auth) {
        return ok(jobService.cancel(id, request != null ? request.note() : null, auth.getName()));
    }

    @PostMapping("/jobs/{id}/complete")
    public ResponseEntity<ApiResponse<JobResponse>> complete(@PathVariable Long id,
                                                             @Valid @RequestBody CompleteJobRequest request,
                                                             Authentication auth) {
        return ok(jobService.completeByAdmin(id, request, auth.getName()));
    }

    @PutMapping("/jobs/{id}/financials")
    public ResponseEntity<ApiResponse<JobResponse>> financials(@PathVariable Long id,
                                                               @Valid @RequestBody JobFinancialsRequest request) {
        return ok(jobService.updateFinancials(id, request));
    }

    // ---------- Technicians ----------

    @GetMapping("/technicians")
    public ResponseEntity<ApiResponse<List<TechnicianResponse>>> technicians() {
        return ok(technicianService.listWithStats());
    }

    @PostMapping("/technicians")
    public ResponseEntity<ApiResponse<TechnicianResponse>> createTechnician(@Valid @RequestBody TechnicianRequest request) {
        return ok(technicianService.create(request));
    }

    @PutMapping("/technicians/{id}")
    public ResponseEntity<ApiResponse<TechnicianResponse>> updateTechnician(@PathVariable Long id,
                                                                            @Valid @RequestBody TechnicianRequest request) {
        return ok(technicianService.update(id, request));
    }

    @PostMapping("/technicians/{id}/active")
    public ResponseEntity<ApiResponse<TechnicianResponse>> setActive(@PathVariable Long id, @RequestParam boolean value) {
        return ok(technicianService.setActive(id, value));
    }

    @PostMapping("/technicians/{id}/approve")
    public ResponseEntity<ApiResponse<TechnicianResponse>> approve(@PathVariable Long id,
                                                                   @Valid @RequestBody(required = false) ApproveTechnicianRequest request) {
        return ok(technicianService.approve(id, request));
    }

    @PostMapping("/technicians/{id}/reject")
    public ResponseEntity<ApiResponse<TechnicianResponse>> reject(@PathVariable Long id) {
        return ok(technicianService.reject(id));
    }

    // ---------- Activity ----------

    @GetMapping("/events")
    public ResponseEntity<ApiResponse<List<JobEventResponse>>> events(@RequestParam(defaultValue = "100") int limit) {
        return ok(jobService.recentEvents(limit));
    }

    private static <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok(ApiResponse.ok(data, "OK"));
    }
}
