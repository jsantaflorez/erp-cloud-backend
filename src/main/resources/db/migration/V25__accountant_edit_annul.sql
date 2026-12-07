-- V25 (2026-12-07) -- Perfiles restringidos: jerarquia estricta de
-- comprobantes, decidida con el usuario (ajusta la matriz de V10):
--   Digitador: solo crea y consulta; para corregir pide al Contador.
--   Auxiliar / Contador: ademas edita y anula (en periodos abiertos).
--   Administrador: todo.
-- Toda edicion y anulacion queda en la bitacora (antes y despues).

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('JOURNAL_ENTRY_UPDATE', 'JOURNAL_ENTRY_ANNUL')
WHERE r.code = 'ACCOUNTANT'
  AND NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = r.id AND y.permission_id = p.id);
