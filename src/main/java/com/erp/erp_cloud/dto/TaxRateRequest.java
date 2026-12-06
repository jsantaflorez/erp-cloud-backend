package com.erp.erp_cloud.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

/** C5: "Nueva tarifa desde": the new rate of a tax and the day it starts. */
public record TaxRateRequest(
        @NotNull(message = "Rate is required") @DecimalMin(value = "0.0", message = "Rate cannot be negative") BigDecimal rate,
        @NotNull(message = "Start date is required") LocalDate validFrom) {
}
