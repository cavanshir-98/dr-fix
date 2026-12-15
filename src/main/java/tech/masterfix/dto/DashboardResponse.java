package tech.masterfix.dto;

import java.math.BigDecimal;

public record DashboardResponse(
        long openJobs,
        long awaitingAcceptance,
        long activeJobs,
        long completedToday,
        long completedThisMonth,
        long cancelledThisMonth,
        BigDecimal revenueThisMonth,
        BigDecimal payoutsThisMonth,
        BigDecimal partsThisMonth,
        BigDecimal profitThisMonth,
        BigDecimal revenueAllTime,
        BigDecimal payoutsAllTime,
        long activeTechnicians,
        long onlineTechnicians
) {}
