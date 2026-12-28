-- V32 (2026-12-28) -- Facturacion electronica, paso 5.4: responsabilidades
-- fiscales del EMISOR (RUT casilla 53, tabla 13.2.6.1 del Anexo FEV 1.9, p. ej.
-- "O-13;O-15" o "R-99-PN"), que van en cbc:TaxLevelCode del XML. Se llenan al
-- configurar la facturacion de la empresa. Aprobado por el usuario el 2026-12-28.
-- Solo agrega una columna.

ALTER TABLE `billing_settings`
  ADD COLUMN `tax_level_codes` varchar(100) DEFAULT NULL AFTER `test_set_id`;
