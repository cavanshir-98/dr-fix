package tech.masterfix.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

/** Admin correction of a job's money. technicianEarning null = recalculate from commission. */
public record JobFinancialsRequest(
        @DecimalMin(value = "0", message = "Amount cannot be negative") BigDecimal jobAmount,
        @DecimalMin(value = "0", message = "Parts cost cannot be negative") BigDecimal partsCost,
        @DecimalMin(value = "0", message = "Earning cannot be negative") BigDecimal technicianEarning
) {}
