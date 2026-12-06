package com.erp.erp_cloud.service.base;

import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.audit.AuditLogService;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.security.context.TenantContext;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Base class for all tenant-aware services.
 * Provides a single access point for the current Company context via TenantContext.
 * Eliminates boilerplate context calls across all accounting services.
 */
public abstract class TenantAwareService {

    protected Long currentTenantId() {
        return TenantContext.getCurrentTenant();
    }

    protected Company currentCompany() {
        return TenantContext.getCurrentCompany();
    }

    // Bitácora general (2026-12-04): every tenant service can record what its
    // users do. Setter injection on purpose: the services keep their
    // constructors, and a service built by hand in a unit test (no Spring)
    // simply records nothing.
    private AuditLogService auditLogService;

    @Autowired(required = false)
    public void setAuditLogService(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    // C6 paso 2: monthly ledger summary for opening balances. Setter-injected
    // like the audit log; null in plain unit tests = everything read live.
    private com.erp.erp_cloud.service.AccountPeriodBalanceService periodBalanceReader;

    @Autowired(required = false)
    public void setPeriodBalanceReader(com.erp.erp_cloud.service.AccountPeriodBalanceService periodBalanceReader) {
        this.periodBalanceReader = periodBalanceReader;
    }

    /** Which months before {@code before} come from the summary, and from which date the ledger is read live. */
    protected com.erp.erp_cloud.service.AccountPeriodBalanceService.Split balanceSplit(
            Long companyId, java.time.LocalDate before) {
        return periodBalanceReader == null
                ? com.erp.erp_cloud.service.AccountPeriodBalanceService.Split.ALL_LIVE
                : periodBalanceReader.split(companyId, before);
    }

    /** Summarized twins of the opening-balance queries; only call when balanceSplit().untilIdx() > 0. */
    protected com.erp.erp_cloud.repository.AccountPeriodBalanceRepository periodSummaries() {
        return periodBalanceReader.summaries();
    }

    protected void audit(AuditEvent event) {
        if (auditLogService != null) {
            auditLogService.record(event);
        }
    }
}