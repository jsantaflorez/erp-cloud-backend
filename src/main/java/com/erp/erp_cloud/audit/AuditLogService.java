package com.erp.erp_cloud.audit;

import com.erp.erp_cloud.security.ClientIpResolver;
import com.erp.erp_cloud.security.UserPrincipal;
import com.erp.erp_cloud.security.context.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Bitacora general (2026-12-04, audit T-01 / F1-02): records who did what,
 * when, from where, and what changed.
 *
 * {@link #record} joins the caller's transaction: if the business operation
 * rolls back, its audit row goes with it (no row for something that never
 * happened). {@link #recordIndependently} commits on its own, for events
 * that must survive the caller's rollback -- a failed or blocked login,
 * whose request ends in an exception.
 *
 * Who and where come from the request: the authenticated UserPrincipal (or
 * the e-mail given for a login), the tenant in TenantContext, the client IP
 * (ClientIpResolver, same rule as the rate limit) and X-Correlation-ID.
 */
@Service
public class AuditLogService {

    private static final Logger log = LoggerFactory.getLogger(AuditLogService.class);

    private final AuditLogWriter writer;
    private final ObjectMapper mapper;
    private final ClientIpResolver clientIpResolver;

    public AuditLogService(AuditLogWriter writer, ObjectMapper mapper, ClientIpResolver clientIpResolver) {
        this.writer = writer;
        this.mapper = mapper;
        this.clientIpResolver = clientIpResolver;
    }

    /** Records an event inside the caller's transaction. */
    @Transactional(propagation = Propagation.REQUIRED)
    public void record(AuditEvent event) {
        write(event, null, null);
    }

    /**
     * Records an event in its own transaction (survives the caller's
     * rollback). {@code companyId}/{@code userEmail} fill in what a login
     * does not have yet in the security context; null = take it from there.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependently(AuditEvent event, Long companyId, String userEmail) {
        write(event, companyId, userEmail);
    }

    private static Long parseIdOrNull(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void write(AuditEvent event, Long companyIdOverride, String emailOverride) {
        UserPrincipal principal = currentPrincipal();
        Long companyId = companyIdOverride != null ? companyIdOverride : currentCompanyId(principal);
        // A login has no principal yet: its SESSION event carries the user id.
        Long userId = principal != null ? principal.getId()
                : (event.entity() == AuditEntity.SESSION ? parseIdOrNull(event.entityId()) : null);
        String email = emailOverride != null ? emailOverride : (principal != null ? principal.getUsername() : null);

        Map<String, Object> changes = AuditDiff.build(mapper, event.before(), event.after());
        String changesJson = changes == null ? null : mapper.writeValueAsString(changes);

        writer.insert(LocalDateTime.now(), companyId, userId, email, event.action().name(),
                event.entity().name(), event.entityId(), event.entityLabel(), event.summary(),
                changesJson, event.reason(), clientIpResolver.currentRequestIp(), currentRequestId());
        log.debug("AUDIT | {} {} {} | company {} | user {}",
                event.action(), event.entity(), event.entityId(), companyId, userId);
    }

    private static UserPrincipal currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal p ? p : null;
    }

    private static Long currentCompanyId(UserPrincipal principal) {
        try {
            return TenantContext.getCurrentTenant();
        } catch (IllegalStateException noTenant) {
            // /api/auth/** runs without a tenant (login, select-company).
            return principal != null ? principal.getCompanyId() : null;
        }
    }

    private static String currentRequestId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest().getHeader("X-Correlation-ID");
        }
        return null;
    }
}
