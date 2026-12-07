package com.erp.erp_cloud.security;

import java.util.List;

/**
 * Alta de empresas, paso 1 (2026-12-07): the standard profiles every company
 * has, with their permission matrix -- the single source for creating them
 * from code. Same matrix the migrations left in the database (V10 + V18 + V24
 * + V25); StandardProfileMatrixIntegrationTest fails if the two drift apart.
 *
 *  - COMPANY_ADMIN: everything. (SYS_ADMIN, "Administrador Global del
 *    Sistema", was retired in V27: global powers are users.platform_admin.)
 *  - ACCOUNTANT (Auxiliar / Contador): journal entries (create, edit, annul in
 *    open periods), chart of accounts, catalogs, third parties, reports.
 *  - DIGITADOR: creates and views journal entries, views chart and catalogs,
 *    creates third parties, reports. Never edits or annuls.
 *  - VIEWER (Consulta): read only.
 * All of them are system roles (locked, can only be duplicated).
 */
public enum StandardProfile {

    COMPANY_ADMIN("Administrador", Perm.ALL_CODES),
    ACCOUNTANT("Auxiliar / Contador", List.of(
            Perm.C_JOURNAL_ENTRY_READ, Perm.C_JOURNAL_ENTRY_CREATE, Perm.C_JOURNAL_ENTRY_UPDATE, Perm.C_JOURNAL_ENTRY_ANNUL,
            Perm.C_ACCOUNT_PLAN_READ, Perm.C_ACCOUNT_PLAN_CREATE, Perm.C_ACCOUNT_PLAN_UPDATE,
            Perm.C_MASTER_DATA_READ, Perm.C_MASTER_DATA_EDIT, Perm.C_THIRD_PARTY_CREATE, Perm.C_REPORT_VIEW)),
    DIGITADOR("Digitador", List.of(
            Perm.C_JOURNAL_ENTRY_READ, Perm.C_JOURNAL_ENTRY_CREATE, Perm.C_ACCOUNT_PLAN_READ,
            Perm.C_MASTER_DATA_READ, Perm.C_THIRD_PARTY_CREATE, Perm.C_REPORT_VIEW)),
    VIEWER("Consulta", List.of(
            Perm.C_JOURNAL_ENTRY_READ, Perm.C_ACCOUNT_PLAN_READ, Perm.C_MASTER_DATA_READ, Perm.C_REPORT_VIEW));

    private final String defaultName;
    private final List<String> permissionCodes;

    StandardProfile(String defaultName, List<String> permissionCodes) {
        this.defaultName = defaultName;
        this.permissionCodes = permissionCodes;
    }

    /** Role code (roles.code). */
    public String code() {
        return name();
    }

    public String defaultName() {
        return defaultName;
    }

    public List<String> permissionCodes() {
        return permissionCodes;
    }

    public static boolean isStandard(String code) {
        for (StandardProfile p : values()) {
            if (p.name().equals(code)) {
                return true;
            }
        }
        return false;
    }
}
