-- V16 (2026-12-03) -- Bloque C, C1 de la auditoria (F2-01): cada
-- comprobante sabe de donde vino.
--
-- Hasta aqui journal_entries no tenia columnas de origen: no habia forma de
-- evitar que una factura se contabilizara dos veces, de ir de la factura a
-- su asiento, ni de impedir que se edite a mano un asiento automatico.
--
--  - origin: MANUAL (digitado), SYSTEM (cierre, apertura SIEWIN, reverso
--    de anulacion) o MODULE (lo genera otro modulo desde un documento suyo).
--  - source_module / source_document_id / source_event_type /
--    source_version: el documento de origen de un asiento MODULE. El
--    indice unico impide contabilizar dos veces el mismo evento del mismo
--    documento (MySQL no compara los NULL, asi que no afecta a MANUAL ni a
--    SYSTEM).
--
-- Se usa varchar y no ENUM de MySQL: Hibernate valida el esquema contra
-- @Enumerated(STRING).
ALTER TABLE `journal_entries`
  ADD COLUMN `origin` varchar(10) NOT NULL DEFAULT 'MANUAL',
  ADD COLUMN `source_module` varchar(30) DEFAULT NULL,
  ADD COLUMN `source_document_id` varchar(64) DEFAULT NULL,
  ADD COLUMN `source_event_type` varchar(40) DEFAULT NULL,
  ADD COLUMN `source_version` int DEFAULT NULL,
  ADD UNIQUE KEY `uk_je_source` (`company_id`, `source_module`, `source_document_id`,
                                 `source_event_type`, `source_version`);

-- Los comprobantes que ya existen de los tipos del sistema (V15) los creo el
-- sistema; el resto se digito.
UPDATE `journal_entries` je
JOIN `document_types` dt ON dt.id = je.document_type_id AND dt.company_id = je.company_id
SET je.origin = 'SYSTEM'
WHERE dt.system_kind IS NOT NULL;
