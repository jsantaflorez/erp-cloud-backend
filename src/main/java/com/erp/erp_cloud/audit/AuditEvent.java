package com.erp.erp_cloud.audit;

/**
 * Bitacora general (2026-12-04): one thing that happened, as the calling
 * service describes it. {@code before}/{@code after} are business snapshots
 * (response DTOs or maps, never JPA entities with lazy relations); the
 * service turns them into a clean diff for changes_json.
 *
 * @param action      what was done
 * @param entity      on what kind of record
 * @param entityId    its id (as text: ids, codes or "2025-12" all fit)
 * @param entityLabel how a person recognizes it (e.g. "CE-15", "110505 Caja")
 * @param summary     one line for the report ("Anulado: digitado dos veces")
 * @param before      state before the action, or null (creation)
 * @param after       state after the action, or null (annulment, deletion)
 * @param reason      the reason the user typed, when the action asks for one
 */
public record AuditEvent(
        AuditAction action,
        AuditEntity entity,
        String entityId,
        String entityLabel,
        String summary,
        Object before,
        Object after,
        String reason) {

    public static AuditEvent of(AuditAction action, AuditEntity entity, Object entityId, String entityLabel) {
        return new AuditEvent(action, entity, entityId == null ? null : String.valueOf(entityId),
                entityLabel, null, null, null, null);
    }

    public AuditEvent withSummary(String value) {
        return new AuditEvent(action, entity, entityId, entityLabel, value, before, after, reason);
    }

    public AuditEvent withBefore(Object value) {
        return new AuditEvent(action, entity, entityId, entityLabel, summary, value, after, reason);
    }

    public AuditEvent withAfter(Object value) {
        return new AuditEvent(action, entity, entityId, entityLabel, summary, before, value, reason);
    }

    public AuditEvent withReason(String value) {
        return new AuditEvent(action, entity, entityId, entityLabel, summary, before, after, value);
    }
}
