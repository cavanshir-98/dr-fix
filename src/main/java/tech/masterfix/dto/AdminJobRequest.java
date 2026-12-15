package tech.masterfix.dto;

import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalTime;

/** Job entered by the manager (phone call, lead from another platform, ...). */
public record AdminJobRequest(
        @Size(max = 120) String fullName,
        @NotBlank(message = "Phone is required")
        @Pattern(regexp = "^[+]?[0-9\\s\\-().]{7,20}$", message = "Invalid phone number") String phone,
        @Size(max = 200) String email,
        @Size(max = 300) String address,
        @Size(max = 120) String city,
        @Size(max = 60) String state,
        @NotBlank(message = "ZIP code is required")
        @Pattern(regexp = "^\\d{5}(-\\d{4})?$", message = "ZIP must be 5 digits") String zipCode,
        @NotBlank(message = "Appliance is required") @Size(max = 120) String applianceType,
        @Size(max = 1000) String description,
        LocalDate preferredDate,
        LocalTime preferredTime,
        @Size(max = 40) String source,
        /** Optional: assign immediately instead of leaving it in the open pool. */
        Long technicianId
) {}
