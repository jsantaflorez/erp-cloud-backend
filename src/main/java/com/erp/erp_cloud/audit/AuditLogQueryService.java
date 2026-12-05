package com.erp.erp_cloud.audit;

import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.service.base.TenantAwareService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Bitácora general, paso 4 (2026-12-04): read side of audit_logs (SELECT only,
 * the table stays append-only). Always scoped to the current company and a
 * date range, the shape of the table's indexes.
 *
 * Logins that failed or were blocked happen before a company is chosen, so
 * they carry company_id NULL; they are shown to a company when the e-mail
 * belongs to one of its users.
 *
 * Times: occurred_at is stored as UTC (serverTimezone=UTC); the report works
 * with instants and shows Colombia time, whatever the server's own zone.
 */
@Service
public class AuditLogQueryService extends TenantAwareService {

    public static final ZoneId COLOMBIA = ZoneId.of("America/Bogota");
    static final int MAX_PAGE_SIZE = 5000;

    private static final String COMPANY_SCOPE = "(a.company_id = ? OR (a.company_id IS NULL AND a.user_email IN ("
            + "SELECT u.email FROM users u JOIN user_roles ur ON ur.user_id = u.id WHERE ur.company_id = ?)))";

    private static final RowMapper<AuditLogEntryDTO> ROW = (rs, i) -> new AuditLogEntryDTO(
            rs.getLong("id"),
            rs.getTimestamp("occurred_at").toInstant().atZone(COLOMBIA).toOffsetDateTime(),
            rs.getObject("user_id", Long.class),
            rs.getString("user_email"),
            rs.getString("action"),
            rs.getString("entity_type"),
            rs.getString("entity_id"),
            rs.getString("entity_label"),
            rs.getString("summary"),
            rs.getString("changes_json"),
            rs.getString("reason"),
            rs.getString("ip"));

    private final JdbcTemplate jdbc;

    public AuditLogQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public AuditLogPageDTO search(LocalDate from, LocalDate to, String userEmail, String action,
                                  String entityType, String text, int page, int size) {
        if (from == null || to == null) {
            throw new InvalidOperationException("Indique el rango de fechas.", "AUDIT_DATE_RANGE_REQUIRED");
        }
        if (to.isBefore(from)) {
            throw new InvalidOperationException("La fecha final es anterior a la inicial.", "INVALID_DATE_RANGE");
        }
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int pageNumber = Math.max(0, page);
        Long companyId = currentTenantId();

        StringBuilder where = new StringBuilder(" WHERE ").append(COMPANY_SCOPE)
                .append(" AND a.occurred_at >= ? AND a.occurred_at < ?");
        List<Object> args = new ArrayList<>(List.of(companyId, companyId,
                Timestamp.from(from.atStartOfDay(COLOMBIA).toInstant()),
                Timestamp.from(to.plusDays(1).atStartOfDay(COLOMBIA).toInstant())));
        if (hasText(userEmail)) {
            where.append(" AND a.user_email = ?");
            args.add(userEmail.trim());
        }
        if (hasText(action)) {
            where.append(" AND a.action = ?");
            args.add(enumName(AuditAction.class, action));
        }
        if (hasText(entityType)) {
            where.append(" AND a.entity_type = ?");
            args.add(enumName(AuditEntity.class, entityType));
        }
        if (hasText(text)) {
            String like = "%" + text.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            where.append(" AND (a.entity_label LIKE ? OR a.summary LIKE ? OR a.reason LIKE ?)");
            args.add(like);
            args.add(like);
            args.add(like);
        }

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs a" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(pageSize);
        pageArgs.add((long) pageNumber * pageSize);
        List<AuditLogEntryDTO> items = jdbc.query(
                "SELECT a.id, a.occurred_at, a.user_id, a.user_email, a.action, a.entity_type, a.entity_id,"
                        + " a.entity_label, a.summary, a.changes_json, a.reason, a.ip FROM audit_logs a" + where
                        + " ORDER BY a.occurred_at DESC, a.id DESC LIMIT ? OFFSET ?",
                ROW, pageArgs.toArray());
        return new AuditLogPageDTO(items, total == null ? 0 : total, pageNumber, pageSize);
    }

    /** E-mails that appear in this company's audit log (filter options). */
    @Transactional(readOnly = true)
    public List<String> users() {
        Long companyId = currentTenantId();
        return jdbc.queryForList("SELECT DISTINCT a.user_email FROM audit_logs a WHERE " + COMPANY_SCOPE
                + " AND a.user_email IS NOT NULL ORDER BY a.user_email LIMIT 500", String.class, companyId, companyId);
    }

    private static <E extends Enum<E>> String enumName(Class<E> type, String value) {
        try {
            return Enum.valueOf(type, value.trim()).name();
        } catch (IllegalArgumentException ex) {
            throw new InvalidOperationException("Filtro no válido: " + value, "INVALID_AUDIT_FILTER");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
