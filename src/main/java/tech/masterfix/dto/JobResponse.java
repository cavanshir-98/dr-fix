package tech.masterfix.dto;

import tech.masterfix.model.BookingStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/** A booking seen as a CRM job (admin + technician views). */
public record JobResponse(
        Long id,
        String confirmationCode,
        String fullName,
        String phone,
        String email,
        String address,
        String city,
        String state,
        String zipCode,
        String applianceType,
        String description,
        LocalDate preferredDate,
        LocalTime preferredTime,
        BookingStatus status,
        LocalDateTime createdAt,
        Long technicianId,
        String technicianName,
        String technicianPhone,
        LocalDateTime assignedAt,
        LocalDateTime acceptedAt,
        LocalDateTime startedAt,
        LocalDateTime completedAt,
        boolean awaitingAcceptance,
        BigDecimal jobAmount,
        BigDecimal partsCost,
        BigDecimal technicianEarning,
        BigDecimal companyEarning,
        String technicianNote,
        Double distanceMiles,
        String source,
        String sourceDetail
) {}
