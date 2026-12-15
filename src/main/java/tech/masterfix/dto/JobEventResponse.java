package tech.masterfix.dto;

import tech.masterfix.model.JobEventType;

import java.time.LocalDateTime;

public record JobEventResponse(
        Long id,
        Long bookingId,
        String confirmationCode,
        Long technicianId,
        String technicianName,
        JobEventType type,
        String note,
        String actor,
        LocalDateTime createdAt
) {}
