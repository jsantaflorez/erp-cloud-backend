package com.erp.erp_cloud.enums;

/**
 * C1 (2026-12-03, audit F1-08): the document types the system creates and
 * uses on its own. Until now they were recognized by their code
 * ("CIERRE", "APERTURA", "ANULACION"), so a user who created a type with one
 * of those codes before the system did would have it silently reused as the
 * system's own. The system now recognizes them by this mark
 * (document_types.system_kind, V15), and those codes are reserved.
 */
public enum DocumentTypeSystemKind {

    /** Year-end closing entry (AccountingPeriodService). */
    CLOSING("CIERRE"),
    /** Opening balances migrated from SIEWIN (SiewinBalanceImportService). */
    OPENING("APERTURA"),
    /** Reverse entry created when a document is annulled. */
    REVERSAL("ANULACION");

    private final String code;

    DocumentTypeSystemKind(String code) {
        this.code = code;
    }

    /** The fixed code the system gives this type; reserved for user-created types. */
    public String code() {
        return code;
    }

    /** True when {@code code} is one of the reserved system codes (case-insensitive). */
    public static boolean isReservedCode(String code) {
        if (code == null) {
            return false;
        }
        for (DocumentTypeSystemKind kind : values()) {
            if (kind.code.equalsIgnoreCase(code.trim())) {
                return true;
            }
        }
        return false;
    }
}
