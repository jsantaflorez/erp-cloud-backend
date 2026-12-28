package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * FE (V30): a sales invoice (FV) or credit/debit note (NC/ND). A DRAFT has no
 * prefix/number; they are assigned atomically when it is issued
 * (NumberingService). Totals always come from adding up the lines, never from
 * recalculating on the total. Every reference (customer, resolution, referenced
 * document, certificate, journal entry) is tied to the same company by a
 * composite foreign key.
 */
@Entity
@Table(name = "sales_documents")
@Getter
@Setter
public class SalesDocument extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 2)
    private SalesDocumentKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private SalesDocumentStatus status = SalesDocumentStatus.DRAFT;

    @Column(name = "resolution_id")
    private Long resolutionId;

    @Column(name = "prefix", length = 4)
    private String prefix;

    @Column(name = "number")
    private Long number;

    @Column(name = "issue_at")
    private LocalDateTime issueAt;

    @Column(name = "due_date")
    private LocalDate dueDate;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    /** DIAN payment form: 1 contado, 2 credito. */
    @Column(name = "payment_form", nullable = false, length = 1)
    private String paymentForm = "1";

    /** DIAN payment means (table 13.3.4.2); 10 = efectivo. */
    @Column(name = "payment_means_code", nullable = false, length = 5)
    private String paymentMeansCode = "10";

    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = "COP";

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "line_extension_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal lineExtensionAmount = BigDecimal.ZERO;

    @Column(name = "allowance_total", nullable = false, precision = 18, scale = 2)
    private BigDecimal allowanceTotal = BigDecimal.ZERO;

    @Column(name = "charge_total", nullable = false, precision = 18, scale = 2)
    private BigDecimal chargeTotal = BigDecimal.ZERO;

    @Column(name = "tax_exclusive_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxExclusiveAmount = BigDecimal.ZERO;

    @Column(name = "tax_total", nullable = false, precision = 18, scale = 2)
    private BigDecimal taxTotal = BigDecimal.ZERO;

    @Column(name = "payable_amount", nullable = false, precision = 18, scale = 2)
    private BigDecimal payableAmount = BigDecimal.ZERO;

    @Column(name = "referenced_document_id")
    private Long referencedDocumentId;

    @Column(name = "correction_concept_code", length = 2)
    private String correctionConceptCode;

    @Column(name = "cufe_cude", length = 96)
    private String cufeCude;

    /** V31: name of the XML sent to the DIAN, assigned once when signing (a resend reuses it). */
    @Column(name = "xml_file_name", length = 40)
    private String xmlFileName;

    /** V31: Cloud Storage path of the signed XML, always under company/&lt;companyId&gt;/. */
    @Column(name = "signed_xml_object", length = 512)
    private String signedXmlObject;

    /** V31: when the DIAN accepted the document. */
    @Column(name = "dian_validated_at")
    private LocalDateTime dianValidatedAt;

    @Column(name = "certificate_id")
    private Long certificateId;

    @Column(name = "channel_used", length = 20)
    private String channelUsed;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version = 0;
}
