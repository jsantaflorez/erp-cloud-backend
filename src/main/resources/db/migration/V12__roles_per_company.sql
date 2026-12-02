-- V12 (2026-12-01) -- Bloque B, B4 de la auditoria (F1-12), ultima parte:
-- roles por compania y FK compuesta en user_roles.
--
-- Hasta aqui existian roles globales (company_id NULL) que cualquier
-- compania podia asignar; por eso user_roles no podia amarrar el rol a la
-- MISMA compania de la asignacion, y la base aceptaba un rol de la compania
-- B en una asignacion de la A. Decision del usuario (2026-12-01): cada
-- compania tiene sus propios roles. Ventajas: FK compuesta estandar (sin
-- triggers) y el futuro editor de roles cambia solo los de esa compania.
--
-- Base local al diagnosticar: 1 rol global (SYS_ADMIN, id 1) con 5
-- asignaciones.

-- 1) Copia de cada rol global en cada compania que lo usa y aun no tiene un
--    rol con ese codigo. Si el nombre ya esta tomado en esa compania (unico
--    por compania), se marca "(sistema)".
INSERT INTO roles (company_id, name, code, system_role)
SELECT DISTINCT ur.company_id,
       CASE WHEN EXISTS (SELECT 1 FROM roles n
                         WHERE n.company_id = ur.company_id AND n.name = g.name)
            THEN CONCAT(g.name, ' (sistema)') ELSE g.name END,
       g.code, g.system_role
FROM user_roles ur
JOIN roles g ON g.id = ur.role_id AND g.company_id IS NULL
WHERE NOT EXISTS (SELECT 1 FROM roles x
                  WHERE x.company_id = ur.company_id AND x.code = g.code);

-- 2) Las copias nuevas (aun sin permisos) heredan los permisos del global.
INSERT INTO role_permissions (role_id, permission_id)
SELECT c.id, rp.permission_id
FROM roles c
JOIN roles g ON g.company_id IS NULL AND g.code = c.code
JOIN role_permissions rp ON rp.role_id = g.id
WHERE c.company_id IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = c.id);

-- 3) Cada asignacion de un rol global pasa al rol de su compania con el
--    mismo codigo (el de menor id si hubiera varios).
UPDATE user_roles ur
JOIN roles g ON g.id = ur.role_id AND g.company_id IS NULL
JOIN (SELECT company_id, code, MIN(id) AS id
      FROM roles WHERE company_id IS NOT NULL
      GROUP BY company_id, code) c
  ON c.company_id = ur.company_id AND c.code = g.code
SET ur.role_id = c.id;

-- 4) Si el usuario ya tenia tambien el rol de la compania, queda repetido:
--    se conserva la asignacion mas antigua.
DELETE ur1 FROM user_roles ur1
JOIN user_roles ur2
  ON ur2.user_id = ur1.user_id AND ur2.company_id = ur1.company_id
 AND ur2.role_id = ur1.role_id AND ur2.id < ur1.id;

-- 5) Fuera los roles globales (sus role_permissions se borran en cascada;
--    ya ninguna asignacion los usa).
DELETE FROM roles WHERE company_id IS NULL;

-- 6) Todo rol pertenece a una compania.
ALTER TABLE `roles`
  MODIFY `company_id` bigint NOT NULL,
  ADD UNIQUE KEY `uk_roles_company_id` (`company_id`, `id`);

-- 7) La asignacion solo puede usar un rol de su misma compania. Conserva el
--    ON DELETE CASCADE de la FK que reemplaza.
ALTER TABLE `user_roles`
  DROP FOREIGN KEY `FK_user_roles_role`;
ALTER TABLE `user_roles`
  ADD CONSTRAINT `fk_user_roles_tenant_role`
      FOREIGN KEY (`company_id`, `role_id`) REFERENCES `roles` (`company_id`, `id`)
      ON DELETE CASCADE;
