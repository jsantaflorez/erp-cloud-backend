package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.BillingCertificateStatus;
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

import java.time.LocalDateTime;

/**
 * FE (V29): a signing certificate of one company. The .p12 and its password
 * live in Secret Manager (secretName). Only one ACTIVE per company (enforced by
 * a generated column + unique index); a new certificate is loaded as PENDING
 * and swapped in the same transaction that retires the old one.
 */
@Entity
@Table(name = "billing_certificates")
@Getter
@Setter
public class BillingCertificate extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "secret_name", nullable = false, length = 255)
    private String secretName;

    @Column(name = "subject", nullable = false, length = 500)
    private String subject;

    @Column(name = "issuer", nullable = false, length = 500)
    private String issuer;

    @Column(name = "serial_number", nullable = false, length = 100)
    private String serialNumber;

    @Column(name = "valid_from", nullable = false)
    private LocalDateTime validFrom;

    @Column(name = "valid_to", nullable = false)
    private LocalDateTime validTo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private BillingCertificateStatus status = BillingCertificateStatus.PENDING;

    @Column(name = "activated_at")
    private LocalDateTime activatedAt;

    @Column(name = "retired_at")
    private LocalDateTime retiredAt;
}
