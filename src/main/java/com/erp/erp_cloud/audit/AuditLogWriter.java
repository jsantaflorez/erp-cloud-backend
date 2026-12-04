package com.erp.erp_cloud.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * Bitacora general (2026-12-04): the ONLY code that touches audit_logs for
 * writing, and it can only INSERT (rule 3 of the user's design: append-only).
 * There is deliberately no JPA entity or repository for the table, so no
 * save()/delete() path exists; AuditLogAppendOnlyTest fails the build if any
 * main source ever issues UPDATE or DELETE against it.
 */
@Component
class AuditLogWriter {

    private static final String INSERT = "INSERT INTO audit_logs "
            + "(occurred_at, company_id, user_id, user_email, action, entity_type, entity_id, entity_label, "
            + "summary, changes_json, reason, ip, request_id) "
            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbc;

    AuditLogWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(LocalDateTime occurredAt, Long companyId, Long userId, String userEmail, String action,
                String entityType, String entityId, String entityLabel, String summary, String changesJson,
                String reason, String ip, String requestId) {
        jdbc.update(INSERT, Timestamp.valueOf(occurredAt), companyId, userId, cut(userEmail, 150), action,
                entityType, cut(entityId, 64), cut(entityLabel, 150), cut(summary, 255), changesJson,
                cut(reason, 500), cut(ip, 45), cut(requestId, 64));
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
