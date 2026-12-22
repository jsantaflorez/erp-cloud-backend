package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.enums.OveragePolicy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * FE (V29): a platform plan. The limit counts only documents ACCEPTED by the
 * DIAN (billing_usage); attempts and rejections are internal metrics and are
 * never charged.
 */
@Entity
@Table(name = "billing_plans")
@Getter
@Setter
public class BillingPlan extends BaseEntity {

    @Id
    @Column(name = "code", length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Column(name = "monthly_docs_limit", nullable = false)
    private Integer monthlyDocsLimit;

    @Enumerated(EnumType.STRING)
    @Column(name = "overage_policy", nullable = false, length = 15)
    private OveragePolicy overagePolicy;

    @Column(name = "grace_days", nullable = false)
    private Integer graceDays = 0;

    @Column(name = "active", nullable = false)
    private boolean active = true;
}
