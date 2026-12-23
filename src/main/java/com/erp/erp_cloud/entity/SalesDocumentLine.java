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

/** FE (V30): one line of a sales document. Quantity and unit price keep 6 decimals; peso amounts 2. */
@Entity
@Table(name = "sales_document_lines")
@Getter
@Setter
public class SalesDocumentLine {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "document_id", nullable = false)
    private Long documentId;

    @Column(name = "line_no", nullable = false)
    private Integer lineNo;

    @Column(name = "product_id")
    private Long productId;

    @Column(name = "description", nullable = false, length = 500)
    private String description;

    @Column(name = "unit_code", nullable = false, length = 10)
    private String unitCode = "94";

    @Column(name = "quantity", nullable = false, precision = 18, scale = 6)
    private BigDecimal quantity;

    @Column(name = "unit_price", nullable = false, precision = 20, scale = 6)
    private BigDecimal unitPrice;

    @Column(name = "discount_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    @Column(name = "line_extension_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal lineExtensionAmount;

    @Column(name = "revenue_account_id")
    private Long revenueAccountId;
}
