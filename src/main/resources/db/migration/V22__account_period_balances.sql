-- V22 (2026-12-06) -- C6 (auditoria F2-07 / F1-07): saldos por cuenta y mes.
--
-- Hoy cada reporte calcula el saldo inicial sumando TODO el historial
-- anterior a la fecha. account_period_balances guarda, por cada mes
-- CERRADO, el movimiento (debito y credito) por cuenta x tercero x centro de
-- costo. Los reportes sumaran esos meses y solo recorreran en vivo los meses
-- abiertos (paso 2 de C6).
--
-- accounting_periods.balances_built_at marca que el resumen de ese mes esta
-- completo. Se borra (y el resumen del mes tambien) cuando el mes se reabre o
-- cuando el libro escribe en el (p. ej. el comprobante de cierre anual). Un
-- mes sin marca se lee en vivo: el resumen solo acelera, nunca decide el
-- resultado.
--
-- Este script llena el resumen de los meses que ya estan cerrados.

CREATE TABLE `account_period_balances` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `year` int NOT NULL,
  `month` int NOT NULL,
  `account_id` bigint NOT NULL,
  `third_party_id` bigint DEFAULT NULL,
  `cost_center_id` bigint DEFAULT NULL,
  `debit` decimal(20,2) NOT NULL,
  `credit` decimal(20,2) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_apb_period` (`company_id`, `year`, `month`),
  KEY `idx_apb_account` (`company_id`, `account_id`, `year`, `month`),
  CONSTRAINT `fk_apb_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`),
  CONSTRAINT `fk_apb_account` FOREIGN KEY (`company_id`, `account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  CONSTRAINT `chk_apb_month` CHECK (`month` BETWEEN 1 AND 12)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE `accounting_periods`
  ADD COLUMN `balances_built_at` datetime(6) DEFAULT NULL;

INSERT INTO `account_period_balances`
  (`company_id`, `year`, `month`, `account_id`, `third_party_id`, `cost_center_id`, `debit`, `credit`)
SELECT p.`company_id`, p.`year`, p.`month`, i.`account_id`, i.`third_party_id`, i.`cost_center_id`,
       SUM(i.`debit`), SUM(i.`credit`)
FROM `accounting_periods` p
JOIN `journal_entries` je
  ON je.`company_id` = p.`company_id`
 AND je.`is_active` = 1
 AND je.`entry_date` >= MAKEDATE(p.`year`, 1) + INTERVAL (p.`month` - 1) MONTH
 AND je.`entry_date` <  MAKEDATE(p.`year`, 1) + INTERVAL p.`month` MONTH
JOIN `journal_entry_items` i
  ON i.`company_id` = je.`company_id` AND i.`journal_entry_id` = je.`id`
WHERE p.`is_open` = 0
GROUP BY p.`company_id`, p.`year`, p.`month`, i.`account_id`, i.`third_party_id`, i.`cost_center_id`;

UPDATE `accounting_periods` SET `balances_built_at` = NOW(6) WHERE `is_open` = 0;
