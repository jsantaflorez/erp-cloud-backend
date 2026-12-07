package com.erp.erp_cloud.audit;

/** Bitacora general (2026-12-04): on what kind of record. Stored by name in audit_logs.entity_type. */
public enum AuditEntity {
    JOURNAL_ENTRY,
    ACCOUNTING_PERIOD,
    FISCAL_YEAR,
    CHART_OF_ACCOUNTS,
    THIRD_PARTY,
    TAX,
    DOCUMENT_TYPE,
    COST_CENTER,
    COMPANY,
    USER,
    USER_ROLE,
    ROLE, // perfiles (editor por empresa)
    LEGAL_TEMPLATE,
    IMPORT_PUC,
    IMPORT_THIRD_PARTIES,
    IMPORT_OPENING_BALANCES,
    SESSION,
    /** C3: a module's posting request (inbox retries). */
    POSTING_REQUEST
}
