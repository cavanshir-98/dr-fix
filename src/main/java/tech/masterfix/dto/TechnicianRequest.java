package tech.masterfix.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public record TechnicianRequest(
        @NotBlank(message = "Name is required") String fullName,
        @NotBlank(message = "Email is required") @Email(message = "Invalid email") String email,
        @NotBlank(message = "Phone is required") String phone,
        /** Required on create, optional on update (blank = keep current). */
        String password,
        @NotBlank(message = "Base ZIP code is required")
        @Pattern(regexp = "^\\d{5}(-\\d{4})?$", message = "ZIP must be 5 digits") String baseZipCode,
        String serviceZipCodes,
        @Min(value = 1, message = "Radius must be at least 1 mile")
        @Max(value = 500, message = "Radius must be at most 500 miles") Integer serviceRadiusMiles,
        @DecimalMin(value = "0", message = "Commission must be 0-100")
        @DecimalMax(value = "100", message = "Commission must be 0-100") BigDecimal commissionPercent,
        String skills,
        Boolean active
) {}
