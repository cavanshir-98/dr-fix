package tech.masterfix.dto;

/** Technician ranked for a job by distance / coverage (admin assign dialog). */
public record TechnicianSuggestion(
        Long technicianId,
        String fullName,
        String phone,
        Double distanceMiles,
        boolean coversZip,
        boolean withinRadius,
        boolean skillMatch,
        long activeJobs
) {}
