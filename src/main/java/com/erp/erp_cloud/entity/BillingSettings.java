package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.BillingChannel;
import com.erp.erp_cloud.enums.BillingEnvironment;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * FE (V29): electronic invoicing configuration of one company. Secrets (PIN,
 * certificate, technical key) are never stored here: *_secret columns hold
 * only the NAME of the secret in Secret Manager, resolved with the company of
 * the session (never one sent by the client).
 */
@Entity
@Table(name = "billing_settings")
@Getter
@Setter
public class BillingSettings extends BaseEntity {

    @Id
    @Column(name = "company_id")
    private Long companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "environment", nullable = false, length = 20)
    private BillingEnvironment environment = BillingEnvironment.HABILITACION;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 20)
    private BillingChannel channel = BillingChannel.DIAN_DIRECT;

    @Column(name = "provider_code", length = 30)
    private String providerCode;

    @Column(name = "software_id", length = 100)
    private String softwareId;

    @Column(name = "software_pin_secret", length = 255)
    private String softwarePinSecret;

    @Column(name = "test_set_id", length = 100)
    private String testSetId;

    /** V32: issuer fiscal responsibilities (RUT box 53) for cbc:TaxLevelCode, e.g. "O-13;O-15" or "R-99-PN". */
    @Column(name = "tax_level_codes", length = 100)
    private String taxLevelCodes;

    @Column(name = "sender_email", length = 150)
    private String senderEmail;

    @Column(name = "invoicing_enabled", nullable = false)
    private boolean invoicingEnabled = false;

    @Column(name = "enabled_at")
    private LocalDateTime enabledAt;

    @Column(name = "enabled_by")
    private Long enabledBy;

    @Column(name = "plan_code", length = 30)
    private String planCode;

    @Column(name = "plan_valid_from")
    private LocalDate planValidFrom;

    @Column(name = "next_plan_code", length = 30)
    private String nextPlanCode;

    @Column(name = "next_plan_from")
    private LocalDate nextPlanFrom;

    @Column(name = "grace_until")
    private LocalDate graceUntil;
}
