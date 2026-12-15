package tech.masterfix.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record TechnicianResponse(
        Long id,
        String fullName,
        String email,
        String phone,
        String baseZipCode,
        String serviceZipCodes,
        Integer serviceRadiusMiles,
        BigDecimal commissionPercent,
        String skills,
        boolean active,
        String approvalStatus,
        Integer experienceYears,
        String applicationNote,
        Double lastLatitude,
        Double lastLongitude,
        LocalDateTime lastLocationAt,
        LocalDateTime lastSeenAt,
        LocalDateTime createdAt,
        Stats stats
) {
    public record Stats(
            long activeJobs,
            long awaitingAcceptance,
            long completedJobs,
            long claimedCount,
            long assignedByAdminCount,
            long declinedCount,
            long releasedCount,
            BigDecimal totalRevenue,
            BigDecimal totalEarned,
            BigDecimal earnedThisMonth,
            BigDecimal revenueThisMonth
    ) {}
}
