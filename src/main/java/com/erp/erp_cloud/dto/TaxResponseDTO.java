package com.erp.erp_cloud.dto;

import com.erp.erp_cloud.enums.TaxCategory;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class TaxResponseDTO {
    private Long id;
    private String code;
    private String name;
    private String type;
    private TaxCategory category;
    private BigDecimal rate;
    private boolean requiresBase;
    private BigDecimal minimumBase;
    private String sign;
    private boolean active;
    // C5: DIAN tax code and since when the current rate applies.
    private String dianTaxCode;
    private String dianTaxName;
    private java.time.LocalDate rateValidFrom;
    // C5: every rate version, so a screen can preview the rate valid on the
    // entry date (Documentos Contables) instead of the latest one.
    private java.util.List<TaxRateDTO> rates;


    // Account info (avoid sending the entire ChartOfAccount entity)
    private Long accountId;
    private String accountCode;
    private String accountName;

    // Audit fields (optional, useful for debugging)
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    // UI Helpers
    // Formatted display field for dropdowns/UI
    private String fullDescription; // e.g., "IVA - 19% (D)"
    private String fullTaxDescription; // e.g., "IVA 19% (Account 240801)"
}