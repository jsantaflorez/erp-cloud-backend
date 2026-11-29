-- V10 (2026-11-26) -- B2 de la auditoria (F1-27): permisos aplicados.
--
-- Hasta aqui la tabla permissions se cargaba en el token pero ningun endpoint
-- la exigia (decidian dos listas de roles en la configuracion). Desde esta
-- version cada endpoint declara su permiso (security/Perm.java) y los roles
-- los reciben aqui. La matriz es la que el usuario aprobo, equivalente a lo
-- que cada perfil podia hacer antes:
--   Administrador (SYS_ADMIN, COMPANY_ADMIN): todo.
--   Auxiliar / Contador (ACCOUNTANT): consultar, crear documentos, plan de
--     cuentas (crear/editar) y datos maestros (terceros, centros de costo,
--     impuestos, tipos de documento), reportes.
--   Consulta (VIEWER): solo consultar y reportes.
-- Un rol con otro codigo no recibe permisos.
--
-- 1) Catalogo. Se conservan JOURNAL_ENTRY_* y ACCOUNT_PLAN_* (ya existian);
--    se agregan los nuevos.
INSERT INTO permissions (resource, action, code, module)
SELECT p.resource, p.action, p.code, p.module
FROM (
  SELECT 'JOURNAL_ENTRY' AS resource, 'READ' AS action, 'JOURNAL_ENTRY_READ' AS code, 'ACCOUNTING' AS module
  UNION ALL SELECT 'JOURNAL_ENTRY', 'CREATE', 'JOURNAL_ENTRY_CREATE', 'ACCOUNTING'
  UNION ALL SELECT 'JOURNAL_ENTRY', 'UPDATE', 'JOURNAL_ENTRY_UPDATE', 'ACCOUNTING'
  UNION ALL SELECT 'JOURNAL_ENTRY', 'ANNUL', 'JOURNAL_ENTRY_ANNUL', 'ACCOUNTING'
  UNION ALL SELECT 'PERIOD', 'CLOSE', 'PERIOD_CLOSE', 'ACCOUNTING'
  UNION ALL SELECT 'PERIOD', 'REOPEN', 'PERIOD_REOPEN', 'ACCOUNTING'
  UNION ALL SELECT 'ACCOUNT_PLAN', 'READ', 'ACCOUNT_PLAN_READ', 'ACCOUNTING'
  UNION ALL SELECT 'ACCOUNT_PLAN', 'CREATE', 'ACCOUNT_PLAN_CREATE', 'ACCOUNTING'
  UNION ALL SELECT 'ACCOUNT_PLAN', 'UPDATE', 'ACCOUNT_PLAN_UPDATE', 'ACCOUNTING'
  UNION ALL SELECT 'MASTER_DATA', 'READ', 'MASTER_DATA_READ', 'ACCOUNTING'
  UNION ALL SELECT 'MASTER_DATA', 'EDIT', 'MASTER_DATA_EDIT', 'ACCOUNTING'
  UNION ALL SELECT 'DOCUMENT_TYPE', 'RESET', 'DOCUMENT_TYPE_RESET', 'ACCOUNTING'
  UNION ALL SELECT 'IMPORT', 'RUN', 'IMPORT_RUN', 'ACCOUNTING'
  UNION ALL SELECT 'ACCOUNT_PLAN', 'RESET', 'COA_RESET', 'ACCOUNTING'
  UNION ALL SELECT 'REPORT', 'VIEW', 'REPORT_VIEW', 'ACCOUNTING'
  UNION ALL SELECT 'COMPANY', 'SETTINGS', 'COMPANY_SETTINGS', 'SETTINGS'
  UNION ALL SELECT 'USER', 'ADMIN', 'USER_ADMIN', 'SECURITY'
) p
WHERE NOT EXISTS (SELECT 1 FROM permissions x WHERE x.code = p.code);

-- 2) Los 8 permisos de usuarios y roles (USER_CREATE, ROLE_READ...) los
--    reemplaza USER_ADMIN. role_permissions se borra en cascada.
DELETE FROM permissions
WHERE code IN ('USER_CREATE', 'USER_READ', 'USER_UPDATE', 'USER_DELETE',
               'ROLE_CREATE', 'ROLE_READ', 'ROLE_UPDATE', 'ROLE_DELETE');

-- 3) Roles estandar de TODAS las companias (y los globales): se rehace su
--    asignacion segun la matriz. Hasta hoy era informativa y desigual entre
--    companias (cada una venia de un script distinto).
DELETE rp FROM role_permissions rp
JOIN roles r ON r.id = rp.role_id
WHERE r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN', 'ACCOUNTANT', 'VIEWER');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON (
     (r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN') AND p.code IN (
        'JOURNAL_ENTRY_READ', 'JOURNAL_ENTRY_CREATE', 'JOURNAL_ENTRY_UPDATE', 'JOURNAL_ENTRY_ANNUL',
        'PERIOD_CLOSE', 'PERIOD_REOPEN',
        'ACCOUNT_PLAN_READ', 'ACCOUNT_PLAN_CREATE', 'ACCOUNT_PLAN_UPDATE',
        'MASTER_DATA_READ', 'MASTER_DATA_EDIT', 'DOCUMENT_TYPE_RESET',
        'IMPORT_RUN', 'COA_RESET', 'REPORT_VIEW', 'COMPANY_SETTINGS', 'USER_ADMIN'))
  OR (r.code = 'ACCOUNTANT' AND p.code IN (
        'JOURNAL_ENTRY_READ', 'JOURNAL_ENTRY_CREATE',
        'ACCOUNT_PLAN_READ', 'ACCOUNT_PLAN_CREATE', 'ACCOUNT_PLAN_UPDATE',
        'MASTER_DATA_READ', 'MASTER_DATA_EDIT', 'REPORT_VIEW'))
  OR (r.code = 'VIEWER' AND p.code IN (
        'JOURNAL_ENTRY_READ', 'ACCOUNT_PLAN_READ', 'MASTER_DATA_READ', 'REPORT_VIEW'))
);
