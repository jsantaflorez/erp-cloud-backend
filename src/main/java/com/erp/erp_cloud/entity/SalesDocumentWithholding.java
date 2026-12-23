package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.WithholdingType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** FE (V30): informative withholding of a sales document (design 5.3): shown, never subtracted from the payable amount. */
@Entity
@Table(name = "sales_document_withholdings")
@Getter
@Setter
public class SalesDocumentWithholding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "withholding_type", nullable = false, length = 15)
    private WithholdingType withholdingType;

    @Column(name = "dian_tax_code", nullable = false, length = 4)
    private String dianTaxCode;

    @Column(name = "tax_id")
    private Long taxId;

    @Column(name = "taxable_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxableAmount;

    @Column(name = "rate", nullable = false, precision = 10, scale = 4)
    private BigDecimal rate;

    @Column(name = "amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal amount;
}
