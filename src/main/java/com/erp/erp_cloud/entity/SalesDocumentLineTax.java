package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/** FE (V30): one tax of a line, with the rate APPLIED at issue time stored (not re-read from the catalog). */
@Entity
@Table(name = "sales_document_line_taxes")
@Getter
@Setter
public class SalesDocumentLineTax {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "line_id", nullable = false)
    private Long lineId;

    @Column(name = "tax_id")
    private Long taxId;

    @Column(name = "dian_tax_code", nullable = false, length = 4)
    private String dianTaxCode;

    @Column(name = "rate", nullable = false, precision = 10, scale = 4)
    private BigDecimal rate;

    @Column(name = "taxable_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxableAmount;

    @Column(name = "tax_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxAmount;
}
