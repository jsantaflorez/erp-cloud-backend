-- V20 (2026-12-05) -- C4 (auditoria F2-09): moneda. Solo la ESTRUCTURA,
-- decidido con el usuario: los libros siguen en la moneda funcional de la
-- empresa (COP) y nada visible cambia hoy. La captura en otra moneda llega
-- con facturacion y tesoreria. Se hace ya porque agregar columnas a
-- journal_entry_items es barato ahora y caro cuando tenga millones de filas.
--
-- - t_companies.functional_currency: moneda de los libros (ISO 4217).
-- - journal_entry_items.currency: moneda en que se origino la linea. Los
--   debit/credit SIEMPRE estan en la moneda funcional. Si la linea es en
--   otra moneda, amount_fx = valor en esa moneda y fx_rate = pesos por
--   unidad; debit/credit = amount_fx * fx_rate (regla en LedgerPostingService).
--   En moneda funcional amount_fx y fx_rate van vacios.
-- - exchange_rates: tasas por empresa, moneda y fecha (la TRM u otra que la
--   empresa use); de aqui la tomaran los modulos.

ALTER TABLE `t_companies`
  ADD COLUMN `functional_currency` char(3) NOT NULL DEFAULT 'COP';

ALTER TABLE `journal_entry_items`
  ADD COLUMN `currency` char(3) NOT NULL DEFAULT 'COP',
  ADD COLUMN `amount_fx` decimal(20,4) DEFAULT NULL,
  ADD COLUMN `fx_rate` decimal(20,10) DEFAULT NULL;

CREATE TABLE `exchange_rates` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `currency` char(3) NOT NULL,
  `rate_date` date NOT NULL,
  `rate` decimal(20,10) NOT NULL,
  `source` varchar(20) NOT NULL DEFAULT 'MANUAL',
  `created_at` datetime(6) NOT NULL,
  `created_by` varchar(150) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_exchange_rates` (`company_id`, `currency`, `rate_date`),
  CONSTRAINT `fk_exchange_rates_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`),
  CONSTRAINT `chk_exchange_rates_positive` CHECK (`rate` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
