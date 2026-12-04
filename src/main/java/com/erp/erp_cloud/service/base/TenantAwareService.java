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

    protected void audit(AuditEvent event) {
        if (auditLogService != null) {
            auditLogService.record(event);
        }
    }
}