package com.erp.erp_cloud.security;

import java.util.List;

/**
 * B2 (auditoría F1-27, 2026-11-26): permisos que exige cada endpoint.
 *
 * Antes la tabla {@code permissions} se cargaba en el token pero ningún
 * endpoint la exigía: decidían dos listas de roles en la configuración
 * ("puede escribir" y "es admin"). Ahora cada endpoint declara su permiso con
 * {@code @PreAuthorize(Perm.X)} y los roles reciben sus permisos en
 * {@code role_permissions} (migración V10, matriz por código de rol).
 * {@code EndpointPermissionCoverageTest} falla si un endpoint de /api/v1 no
 * declara permiso.
 *
 * Las autoridades del token llevan el prefijo {@code PERM_}
 * ({@link UserPrincipal#PERMISSION_PREFIX}); los códigos de la base no.
 */
public final class Perm {

    private Perm() {
    }

    // Códigos (sin prefijo), tal como están en la tabla permissions.
    public static final String C_JOURNAL_ENTRY_READ = "JOURNAL_ENTRY_READ";
    public static final String C_JOURNAL_ENTRY_CREATE = "JOURNAL_ENTRY_CREATE";
    public static final String C_JOURNAL_ENTRY_UPDATE = "JOURNAL_ENTRY_UPDATE";
    public static final String C_JOURNAL_ENTRY_ANNUL = "JOURNAL_ENTRY_ANNUL";
    public static final String C_PERIOD_CLOSE = "PERIOD_CLOSE";
    public static final String C_PERIOD_REOPEN = "PERIOD_REOPEN";
    public static final String C_ACCOUNT_PLAN_READ = "ACCOUNT_PLAN_READ";
    public static final String C_ACCOUNT_PLAN_CREATE = "ACCOUNT_PLAN_CREATE";
    public static final String C_ACCOUNT_PLAN_UPDATE = "ACCOUNT_PLAN_UPDATE";
    public static final String C_MASTER_DATA_READ = "MASTER_DATA_READ";
    public static final String C_MASTER_DATA_EDIT = "MASTER_DATA_EDIT";
    public static final String C_DOCUMENT_TYPE_RESET = "DOCUMENT_TYPE_RESET";
    public static final String C_IMPORT_RUN = "IMPORT_RUN";
    public static final String C_COA_RESET = "COA_RESET";
    public static final String C_REPORT_VIEW = "REPORT_VIEW";
    public static final String C_COMPANY_SETTINGS = "COMPANY_SETTINGS";
    public static final String C_USER_ADMIN = "USER_ADMIN";
    public static final String C_AUDIT_VIEW = "AUDIT_VIEW"; // V18 (bitácora)
    public static final String C_THIRD_PARTY_CREATE = "THIRD_PARTY_CREATE"; // V24 (crear terceros sin editarlos)
    public static final String C_INVOICE_READ = "INVOICE_READ"; // V33 (facturacion electronica: ver)
    public static final String C_INVOICE_ISSUE = "INVOICE_ISSUE"; // V33 (facturacion electronica: crear, emitir, enviar)
    /**
     * V26: global platform administrator (users.platform_admin), not a row of
     * the permissions catalog and not part of any profile -- hence not in
     * ALL_CODES. Only for platform endpoints (crear empresas).
     */
    public static final String C_PLATFORM_ADMIN = "PLATFORM_ADMIN";

    /** Every permission code the application checks (the V10 catalog). */
    public static final List<String> ALL_CODES = List.of(
            C_JOURNAL_ENTRY_READ, C_JOURNAL_ENTRY_CREATE, C_JOURNAL_ENTRY_UPDATE, C_JOURNAL_ENTRY_ANNUL,
            C_PERIOD_CLOSE, C_PERIOD_REOPEN,
            C_ACCOUNT_PLAN_READ, C_ACCOUNT_PLAN_CREATE, C_ACCOUNT_PLAN_UPDATE,
            C_MASTER_DATA_READ, C_MASTER_DATA_EDIT, C_DOCUMENT_TYPE_RESET,
            C_IMPORT_RUN, C_COA_RESET, C_REPORT_VIEW, C_COMPANY_SETTINGS, C_USER_ADMIN, C_AUDIT_VIEW,
            C_THIRD_PARTY_CREATE, C_INVOICE_READ, C_INVOICE_ISSUE);

    // Expresiones para @PreAuthorize (constantes de compilación).
    public static final String JOURNAL_ENTRY_READ = "hasAuthority('PERM_JOURNAL_ENTRY_READ')";
    public static final String JOURNAL_ENTRY_CREATE = "hasAuthority('PERM_JOURNAL_ENTRY_CREATE')";
    public static final String JOURNAL_ENTRY_UPDATE = "hasAuthority('PERM_JOURNAL_ENTRY_UPDATE')";
    public static final String JOURNAL_ENTRY_ANNUL = "hasAuthority('PERM_JOURNAL_ENTRY_ANNUL')";
    public static final String PERIOD_CLOSE = "hasAuthority('PERM_PERIOD_CLOSE')";
    public static final String PERIOD_REOPEN = "hasAuthority('PERM_PERIOD_REOPEN')";
    public static final String ACCOUNT_PLAN_READ = "hasAuthority('PERM_ACCOUNT_PLAN_READ')";
    public static final String ACCOUNT_PLAN_CREATE = "hasAuthority('PERM_ACCOUNT_PLAN_CREATE')";
    public static final String ACCOUNT_PLAN_UPDATE = "hasAuthority('PERM_ACCOUNT_PLAN_UPDATE')";
    public static final String MASTER_DATA_READ = "hasAuthority('PERM_MASTER_DATA_READ')";
    public static final String MASTER_DATA_EDIT = "hasAuthority('PERM_MASTER_DATA_EDIT')";
    public static final String DOCUMENT_TYPE_RESET = "hasAuthority('PERM_DOCUMENT_TYPE_RESET')";
    public static final String IMPORT_RUN = "hasAuthority('PERM_IMPORT_RUN')";
    public static final String COA_RESET = "hasAuthority('PERM_COA_RESET')";
    public static final String REPORT_VIEW = "hasAuthority('PERM_REPORT_VIEW')";
    public static final String COMPANY_SETTINGS = "hasAuthority('PERM_COMPANY_SETTINGS')";
    public static final String INVOICE_READ = "hasAuthority('PERM_INVOICE_READ')";
    public static final String INVOICE_ISSUE = "hasAuthority('PERM_INVOICE_ISSUE')";
    public static final String USER_ADMIN = "hasAuthority('PERM_USER_ADMIN')";
    public static final String AUDIT_VIEW = "hasAuthority('PERM_AUDIT_VIEW')";
    public static final String THIRD_PARTY_CREATE = "hasAuthority('PERM_THIRD_PARTY_CREATE')";
    public static final String PLATFORM_ADMIN = "hasAuthority('PERM_PLATFORM_ADMIN')";

    /**
     * Only for what every user with a role in the company needs regardless of
     * profile and that changes no accounting data: the active company, the
     * company switcher, the list of cities. The coverage test only allows it
     * on an explicit list of endpoints.
     */
    public static final String ANY_COMPANY_USER = "isAuthenticated()";
}
