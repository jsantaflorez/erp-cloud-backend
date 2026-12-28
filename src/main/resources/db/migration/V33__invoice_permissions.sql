-- V33 (2026-12-28) -- Facturacion electronica, paso 5.4 D2: permisos para facturar.
-- Aprobado por el usuario el 2026-12-28:
--  * INVOICE_READ: ver facturas de venta, sus envios a la DIAN y su PDF.
--  * INVOICE_ISSUE: crear, emitir, firmar y enviar facturas a la DIAN.
-- Por defecto SOLO el perfil Administrador (COMPANY_ADMIN) los tiene. Los
-- perfiles contables (Auxiliar / Contador, Digitador, Consulta) NO, para que
-- contabilidad no quede facturando desde el primer dia; el administrador de
-- cada empresa los asigna despues al perfil que corresponda (Facturador,
-- Ventas/Caja o el contador de una pyme).

INSERT INTO permissions (resource, action, code, module)
SELECT p.resource, p.action, p.code, p.module
FROM (
  SELECT 'INVOICE' AS resource, 'READ' AS action, 'INVOICE_READ' AS code, 'BILLING' AS module
  UNION ALL
  SELECT 'INVOICE', 'ISSUE', 'INVOICE_ISSUE', 'BILLING'
) p
WHERE NOT EXISTS (SELECT 1 FROM permissions x WHERE x.code = p.code);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('INVOICE_READ', 'INVOICE_ISSUE')
WHERE r.code = 'COMPANY_ADMIN'
  AND NOT EXISTS (SELECT 1 FROM role_permissions y WHERE y.role_id = r.id AND y.permission_id = p.id);
