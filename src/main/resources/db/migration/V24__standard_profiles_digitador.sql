-- V24 (2026-12-07) -- Perfiles restringidos, paso 1.
-- Decidido con el usuario:
--  * Nuevo permiso THIRD_PARTY_CREATE: crear terceros (p. ej. con el boton +
--    del comprobante) sin poder editar ni desactivar los existentes. Crear un
--    tercero deja de exigir MASTER_DATA_EDIT.
--  * Perfil estandar DIGITADOR: consulta y crea comprobantes, consulta plan de
--    cuentas y catalogos, crea terceros y ve reportes. La edicion y anulacion
--    quedan para perfiles superiores (la bitacora registra antes y despues).
--  * Toda empresa tiene los 4 perfiles estandar (Administrador, Auxiliar /
--    Contador, Digitador, Consulta), marcados system_role.

-- 1) Permiso nuevo.
INSERT INTO permissions (resource, action, code, module)
SELECT 'THIRD_PARTY', 'CREATE', 'THIRD_PARTY_CREATE', 'ACCOUNTING'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM permissions x WHERE x.code = 'THIRD_PARTY_CREATE');

-- 2) Administradores.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code = 'THIRD_PARTY_CREATE'
WHERE r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN')
  AND NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = r.id AND y.permission_id = p.id);

-- 3) Todo perfil que ya podia editar datos maestros conserva la creacion de terceros.
INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, p.id
FROM role_permissions rp
JOIN permissions me ON me.id = rp.permission_id AND me.code = 'MASTER_DATA_EDIT'
JOIN permissions p ON p.code = 'THIRD_PARTY_CREATE'
WHERE NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = rp.role_id AND y.permission_id = p.id);

-- 4) Los 4 perfiles estandar en toda empresa que no los tenga. Si el nombre ya
--    lo usa otro perfil de esa empresa, se marca "(estandar)".
INSERT INTO roles (company_id, name, code, system_role)
SELECT c.company_id,
       CASE WHEN EXISTS (SELECT 1 FROM roles n WHERE n.company_id = c.company_id AND n.name = s.name)
            THEN CONCAT(s.name, ' (estándar)') ELSE s.name END,
       s.code, b'1'
FROM t_companies c
CROSS JOIN (
  SELECT 'COMPANY_ADMIN' AS code, 'Administrador' AS name
  UNION ALL SELECT 'ACCOUNTANT', 'Auxiliar / Contador'
  UNION ALL SELECT 'DIGITADOR', 'Digitador'
  UNION ALL SELECT 'VIEWER', 'Consulta'
) s
WHERE NOT EXISTS (SELECT 1 FROM roles x WHERE x.company_id = c.company_id AND x.code = s.code);

UPDATE roles SET system_role = b'1'
WHERE code IN ('SYS_ADMIN', 'COMPANY_ADMIN', 'ACCOUNTANT', 'DIGITADOR', 'VIEWER');

-- 5) Perfiles estandar sin permisos (los recien creados) reciben la matriz.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON (
     (r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN'))
  OR (r.code = 'ACCOUNTANT' AND p.code IN (
        'JOURNAL_ENTRY_READ', 'JOURNAL_ENTRY_CREATE',
        'ACCOUNT_PLAN_READ', 'ACCOUNT_PLAN_CREATE', 'ACCOUNT_PLAN_UPDATE',
        'MASTER_DATA_READ', 'MASTER_DATA_EDIT', 'THIRD_PARTY_CREATE', 'REPORT_VIEW'))
  OR (r.code = 'DIGITADOR' AND p.code IN (
        'JOURNAL_ENTRY_READ', 'JOURNAL_ENTRY_CREATE', 'ACCOUNT_PLAN_READ',
        'MASTER_DATA_READ', 'THIRD_PARTY_CREATE', 'REPORT_VIEW'))
  OR (r.code = 'VIEWER' AND p.code IN (
        'JOURNAL_ENTRY_READ', 'ACCOUNT_PLAN_READ', 'MASTER_DATA_READ', 'REPORT_VIEW'))
)
WHERE NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = r.id);
