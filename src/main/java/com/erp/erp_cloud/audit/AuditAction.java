package com.erp.erp_cloud.audit;

/** Bitacora general (2026-12-04): what was done. Stored by name in audit_logs.action. */
public enum AuditAction {
    CREATE,
    UPDATE,
    DUPLICATE,
    ANNUL,
    ACTIVATE,
    DEACTIVATE,
    DELETE,
    CLOSE,
    REOPEN,
    IMPORT,
    LOGIN_SUCCESS,
    LOGIN_FAILURE,
    LOGIN_BLOCKED
}
