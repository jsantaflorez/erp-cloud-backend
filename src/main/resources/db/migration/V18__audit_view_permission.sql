-- V18 (2026-12-04) -- Bitacora general, paso 4: permiso para consultar el
-- reporte de bitacora (AUDIT_VIEW). Se asigna al perfil Administrador
-- (SYS_ADMIN / COMPANY_ADMIN) de todas las empresas; los demas perfiles no
-- lo tienen por defecto (la bitacora muestra lo que hizo cada usuario).

INSERT INTO permissions (resource, action, code, module)
SELECT 'AUDIT', 'VIEW', 'AUDIT_VIEW', 'SECURITY'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM permissions x WHERE x.code = 'AUDIT_VIEW');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code = 'AUDIT_VIEW'
WHERE r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN')
  AND NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = r.id AND y.permission_id = p.id);
