package com.erp.erp_cloud.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import org.hibernate.annotations.Immutable;

import java.math.BigDecimal;

/**
 * C6 (2026-12-06, V22): one row of the monthly ledger summary -- debits and
 * credits of a closed month per account x third party x cost center. Written
 * only by AccountPeriodBalanceService (plain SQL); mapped read-only so the
 * report queries can join it like JournalEntryItem.
 */
@Entity
@Immutable
@Table(name = "account_period_balances")
@Getter
public class AccountPeriodBalance {

    @Id
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "year", nullable = false)
    private Integer year;

    @Column(name = "month", nullable = false)
    private Integer month;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false)
    private ChartOfAccounts account;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "third_party_id")
    private ThirdParty thirdParty;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cost_center_id")
    private CostCenter costCenter;

    @Column(name = "debit", nullable = false, precision = 20, scale = 2)
    private BigDecimal debit;

    @Column(name = "credit", nullable = false, precision = 20, scale = 2)
    private BigDecimal credit;
}
