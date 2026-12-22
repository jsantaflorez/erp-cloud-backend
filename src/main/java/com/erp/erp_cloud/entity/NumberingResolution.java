package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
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

import java.time.LocalDate;

/**
 * FE (V29): a DIAN numbering resolution. Only one ACTIVE per company + kind +
 * prefix (generated column active_marker + unique index; the column is not
 * mapped). nextNo is taken under SELECT ... FOR UPDATE when a document is
 * issued; a number once assigned is never reused (design 5.1).
 */
@Entity
@Table(name = "numbering_resolutions")
@Getter
@Setter
public class NumberingResolution extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "doc_kind", nullable = false, length = 10)
    private SalesDocumentKind docKind;

    @Column(name = "resolution_number", length = 50)
    private String resolutionNumber;

    @Column(name = "resolution_date")
    private LocalDate resolutionDate;

    @Column(name = "prefix", nullable = false, length = 4)
    private String prefix = "";

    @Column(name = "range_from", nullable = false)
    private Long rangeFrom;

    @Column(name = "range_to", nullable = false)
    private Long rangeTo;

    @Column(name = "next_no", nullable = false)
    private Long nextNo;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to", nullable = false)
    private LocalDate validTo;

    @Column(name = "technical_key_secret", length = 255)
    private String technicalKeySecret;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private NumberingResolutionStatus status = NumberingResolutionStatus.PENDING;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version = 0;
}
