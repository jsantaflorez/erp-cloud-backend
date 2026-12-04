-- V15 (2026-12-03) -- Bloque C, C1 de la auditoria (F1-08): los tipos de
-- documento del sistema se reconocen por una marca, no por su codigo.
--
-- Hasta aqui CIERRE, APERTURA y ANULACION se buscaban por codigo: si un
-- usuario creaba antes un tipo con uno de esos codigos, el sistema lo
-- reutilizaba como propio. Desde esta version:
--  - system_kind = CLOSING / OPENING / REVERSAL marca los tipos del sistema
--    (NULL = tipo creado por el usuario), uno por compania;
--  - los codigos CIERRE, APERTURA y ANULACION quedan reservados.
--
-- Los tipos que ya existen con esos codigos se marcan como del sistema:
-- hasta hoy solo el sistema los usaba como tales.
ALTER TABLE `document_types`
  ADD COLUMN `system_kind` varchar(20) DEFAULT NULL;

UPDATE `document_types` SET `system_kind` = 'CLOSING'  WHERE UPPER(`code`) = 'CIERRE';
UPDATE `document_types` SET `system_kind` = 'OPENING'  WHERE UPPER(`code`) = 'APERTURA';
UPDATE `document_types` SET `system_kind` = 'REVERSAL' WHERE UPPER(`code`) = 'ANULACION';

ALTER TABLE `document_types`
  ADD UNIQUE KEY `uk_document_types_company_system_kind` (`company_id`, `system_kind`);
