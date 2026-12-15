package tech.masterfix.dto;

import jakarta.validation.constraints.*;

/** Public "Join as a technician" form. */
public record TechnicianApplicationRequest(
        @NotBlank(message = "Name is required") @Size(max = 120) String fullName,
        @NotBlank(message = "Email is required") @Email(message = "Invalid email") String email,
        @NotBlank(message = "Phone is required")
        @Pattern(regexp = "^[+]?[0-9\\s\\-()]{7,20}$", message = "Invalid phone number") String phone,
        @NotBlank(message = "Password is required")
        @Size(min = 6, max = 100, message = "Password must be at least 6 characters") String password,
        @NotBlank(message = "ZIP code is required")
        @Pattern(regexp = "^\\d{5}(-\\d{4})?$", message = "ZIP must be 5 digits") String baseZipCode,
        @Min(value = 1, message = "Radius must be at least 1 mile")
        @Max(value = 200, message = "Radius must be at most 200 miles") Integer serviceRadiusMiles,
        @Size(max = 1000) String skills,
        @Min(value = 0, message = "Experience cannot be negative")
        @Max(value = 60, message = "Experience looks wrong") Integer experienceYears,
        @Size(max = 1000, message = "Message is too long") String note,
        /** Honeypot field: real users leave it empty, bots fill it. */
        String website
) {}
