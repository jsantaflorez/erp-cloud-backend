package com.erp.erp_cloud.audit;

import java.util.List;

/** A page of the audit-log report. */
public record AuditLogPageDTO(List<AuditLogEntryDTO> items, long total, int page, int size) {
}
