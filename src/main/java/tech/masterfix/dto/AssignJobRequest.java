package tech.masterfix.dto;

import jakarta.validation.constraints.NotNull;

public record AssignJobRequest(@NotNull(message = "Technician is required") Long technicianId) {}
