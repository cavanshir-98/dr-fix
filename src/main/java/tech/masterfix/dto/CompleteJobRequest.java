package tech.masterfix.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CompleteJobRequest(
        @NotNull(message = "Job amount is required")
        @DecimalMin(value = "0", message = "Amount cannot be negative") BigDecimal jobAmount,
        @DecimalMin(value = "0", message = "Parts cost cannot be negative") BigDecimal partsCost,
        @Size(max = 1000) String note
) {}
