-- V27 (2026-12-07) -- Retiro del rol SYS_ADMIN ("Administrador Global del
-- Sistema"). Decidido con el usuario ("cero deudas tecnicas", sin clientes en
-- produccion todavia): desde V12 cada empresa tenia su propia copia y solo
-- valia dentro de ella (los mismos permisos que Administrador), con un nombre
-- que sugeria poder global. Lo global ahora es users.platform_admin (V26).
--
-- 1) Quien tenia SYS_ADMIN y no tenia Administrador en esa empresa pasa a
--    Administrador (mismos permisos que antes).
UPDATE user_roles ur
JOIN roles s ON s.id = ur.role_id AND s.code = 'SYS_ADMIN'
JOIN roles a ON a.company_id = ur.company_id AND a.code = 'COMPANY_ADMIN'
SET ur.role_id = a.id
WHERE NOT EXISTS (SELECT 1 FROM (SELECT * FROM user_roles) x
                  WHERE x.user_id = ur.user_id AND x.company_id = ur.company_id AND x.role_id = a.id);

-- 2) Las asignaciones de SYS_ADMIN que quedan (el usuario ya era Administrador)
--    y el rol mismo desaparecen; role_permissions y user_roles caen en cascada.
DELETE FROM roles WHERE code = 'SYS_ADMIN';
