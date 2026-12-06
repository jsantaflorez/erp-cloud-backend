package com.erp.erp_cloud.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** C5: one version of a tax's rate (validTo null = current). */
public record TaxRateDTO(Long id, BigDecimal rate, LocalDate validFrom, LocalDate validTo,
                         LocalDateTime createdAt, String createdBy) {
}
