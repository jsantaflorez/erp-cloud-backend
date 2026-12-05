package com.erp.erp_cloud.audit;

import java.time.OffsetDateTime;

/**
 * One row of the audit-log report (bitácora, paso 4). {@code occurredAt} is
 * already in Colombia time; {@code changesJson} is the clean diff written by
 * {@link AuditDiff} ({"after"} / {"before"} / {"changes"}), or null.
 */
public record AuditLogEntryDTO(
        Long id,
        OffsetDateTime occurredAt,
        Long userId,
        String userEmail,
        String action,
        String entityType,
        String entityId,
        String entityLabel,
        String summary,
        String changesJson,
        String reason,
        String ip) {
}
