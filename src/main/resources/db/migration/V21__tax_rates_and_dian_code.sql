-- V21 (2026-12-05) -- C5 (auditoria F2-03): impuestos con vigencias y
-- codigo DIAN. Decidido con el usuario: codigo obligatorio y autocompletado;
-- las tarifas cambian con "Nueva tarifa desde".
--
-- 1. taxes.dian_tax_code: codigo de tributo de la DIAN (01 IVA, 04 INC,
--    05 ReteIVA, 06 ReteRenta, 07 ReteICA...). Se autocompleta segun el
--    tipo; los que no se puedan deducir quedan vacios y la aplicacion lo
--    pide al editarlos.
-- 2. tax_rates: historial de tarifas de cada impuesto, con vigencia desde /
--    hasta (hasta vacio = vigente). La tarifa actual de cada impuesto queda
--    como primera version, valida "desde siempre" (1900-01-01), para que los
--    comprobantes viejos se recalculen igual que antes si se editan.
--    taxes.rate se conserva como la tarifa de la ultima version.
-- 3. journal_entry_items.tax_rate: la tarifa APLICADA en esa linea. Un
--    cambio de tarifa nunca altera lo ya contabilizado. Las lineas
--    existentes toman la tarifa actual de su impuesto.

ALTER TABLE `taxes`
  ADD COLUMN `dian_tax_code` varchar(4) DEFAULT NULL;

UPDATE `taxes` SET `dian_tax_code` = CASE
    WHEN UPPER(`type`) LIKE 'RETEFUENTE%' OR UPPER(`type`) LIKE 'RETERENTA%' THEN '06'
    WHEN UPPER(`type`) LIKE 'RETEICA%' THEN '07'
    WHEN UPPER(`type`) LIKE 'RETEIVA%' THEN '05'
    WHEN UPPER(`type`) LIKE 'IMPOCONSUMO%' OR UPPER(`type`) LIKE 'INC%' THEN '04'
    WHEN UPPER(`type`) LIKE 'IVA%' OR `category` = 'IVA' THEN '01'
    WHEN UPPER(`type`) = 'ICA' THEN '03'
    ELSE NULL
  END;

CREATE TABLE `tax_rates` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `tax_id` bigint NOT NULL,
  `rate` decimal(10,4) NOT NULL,
  `valid_from` date NOT NULL,
  `valid_to` date DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `created_by` varchar(150) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tax_rates_from` (`company_id`, `tax_id`, `valid_from`),
  KEY `idx_tax_rates_lookup` (`company_id`, `tax_id`, `valid_from`, `valid_to`),
  CONSTRAINT `fk_tax_rates_tax`
    FOREIGN KEY (`company_id`, `tax_id`) REFERENCES `taxes` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `chk_tax_rates_range` CHECK (`valid_to` IS NULL OR `valid_to` >= `valid_from`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO `tax_rates` (`company_id`, `tax_id`, `rate`, `valid_from`, `valid_to`, `created_at`, `created_by`)
SELECT t.`company_id`, t.`id`, t.`rate`, '1900-01-01', NULL, NOW(6), 'V21'
FROM `taxes` t;

ALTER TABLE `journal_entry_items`
  ADD COLUMN `tax_rate` decimal(10,4) DEFAULT NULL;

UPDATE `journal_entry_items` i
JOIN `taxes` t ON t.`id` = i.`tax_id` AND t.`company_id` = i.`company_id`
SET i.`tax_rate` = t.`rate`
WHERE i.`tax_id` IS NOT NULL;
