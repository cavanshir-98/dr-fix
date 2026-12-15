package tech.masterfix.dto;

import java.util.List;

/** Everything the technician app needs in one call. */
public record TechnicianDashboard(
        TechnicianResponse me,
        List<JobResponse> myJobs,
        List<JobResponse> availableJobs,
        String locationSource
) {}
