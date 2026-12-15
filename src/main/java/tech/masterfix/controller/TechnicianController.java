package tech.masterfix.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import tech.masterfix.dto.*;
import tech.masterfix.service.JobService;
import tech.masterfix.service.TechnicianService;

/** Technician app API. Secured with ROLE_TECHNICIAN; the logged-in email identifies the technician. */
@RestController
@RequestMapping("/api/tech")
public class TechnicianController {

    private final JobService jobService;
    private final TechnicianService technicianService;

    public TechnicianController(JobService jobService, TechnicianService technicianService) {
        this.jobService = jobService;
        this.technicianService = technicianService;
    }

    /** Public: "Join as a technician" application (no login required). */
    @PostMapping("/apply")
    public ResponseEntity<ApiResponse<Object>> apply(@Valid @RequestBody TechnicianApplicationRequest request) {
        technicianService.apply(request);
        return ok(null, "Application received");
    }

    @GetMapping("/dashboard")
    public ResponseEntity<ApiResponse<TechnicianDashboard>> dashboard(Authentication auth) {
        return ok(jobService.technicianDashboard(auth.getName()), "OK");
    }

    @PostMapping("/jobs/{id}/claim")
    public ResponseEntity<ApiResponse<JobResponse>> claim(@PathVariable Long id, Authentication auth) {
        return ok(jobService.claim(auth.getName(), id), "Job is yours");
    }

    @PostMapping("/jobs/{id}/accept")
    public ResponseEntity<ApiResponse<JobResponse>> accept(@PathVariable Long id, Authentication auth) {
        return ok(jobService.accept(auth.getName(), id), "Job accepted");
    }

    @PostMapping("/jobs/{id}/decline")
    public ResponseEntity<ApiResponse<JobResponse>> decline(@PathVariable Long id,
                                                            @Valid @RequestBody(required = false) NoteRequest request,
                                                            Authentication auth) {
        return ok(jobService.decline(auth.getName(), id, request != null ? request.note() : null), "Job returned");
    }

    @PostMapping("/jobs/{id}/start")
    public ResponseEntity<ApiResponse<JobResponse>> start(@PathVariable Long id, Authentication auth) {
        return ok(jobService.start(auth.getName(), id), "Job started");
    }

    @PostMapping("/jobs/{id}/complete")
    public ResponseEntity<ApiResponse<JobResponse>> complete(@PathVariable Long id,
                                                             @Valid @RequestBody CompleteJobRequest request,
                                                             Authentication auth) {
        return ok(jobService.completeByTechnician(auth.getName(), id, request), "Job completed");
    }

    @PostMapping("/location")
    public ResponseEntity<ApiResponse<Object>> location(@Valid @RequestBody LocationRequest request, Authentication auth) {
        technicianService.updateLocation(technicianService.getByEmail(auth.getName()), request);
        return ok(null, "Location updated");
    }

    private static <T> ResponseEntity<ApiResponse<T>> ok(T data, String message) {
        return ResponseEntity.ok(ApiResponse.ok(data, message));
    }
}
