package tech.masterfix.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

/** Manager sets the terms when approving an application. Null = keep current value. */
public record ApproveTechnicianRequest(
        @DecimalMin(value = "0", message = "Commission must be 0-100")
        @DecimalMax(value = "100", message = "Commission must be 0-100") BigDecimal commissionPercent,
        @Min(value = 1, message = "Radius must be at least 1 mile")
        @Max(value = 500, message = "Radius must be at most 500 miles") Integer serviceRadiusMiles
) {}
