-- V19 (2026-12-05) -- C3 (auditoria F2-06 / F1-16): solicitudes de
-- contabilizacion de los modulos (outbox transaccional).
--
-- Un modulo (facturacion, tesoreria, nomina...) guarda aqui, EN LA MISMA
-- transaccion que su documento, el asiento que quiere contabilizar. Un
-- proceso aparte (rele, disparado por Cloud Scheduler) lo toma y lo
-- contabiliza por LedgerPostingService. Si falla (mes cerrado, cuenta
-- inactiva...), queda en la bandeja con el motivo, para corregir y
-- reintentar. Asi la factura nunca se pierde ni falla por el asiento.
--
-- - uk_pr_source: un mismo evento de un documento se encola una sola vez
--   (mismas columnas que uk_je_source de journal_entries, V16): reintentar
--   jamas contabiliza dos veces.
-- - payload: el JournalEntryRequest del asiento, en JSON (LONGTEXT, igual
--   que journal_entry_history.snapshot).
-- - status: PENDING (por procesar), POSTED (contabilizado), FAILED (necesita
--   correccion; se reintenta desde la bandeja), CANCELLED.
-- - next_attempt_at: el rele solo toma PENDING con next_attempt_at vencido
--   (espera creciente tras un error inesperado). idx_pr_due es el indice
--   de esa consulta (SELECT ... FOR UPDATE SKIP LOCKED).

CREATE TABLE `posting_requests` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `source_module` varchar(30) NOT NULL,
  `source_document_id` varchar(64) NOT NULL,
  `source_event_type` varchar(40) NOT NULL,
  `source_version` int NOT NULL DEFAULT 1,
  `payload` longtext NOT NULL,
  `status` varchar(12) NOT NULL DEFAULT 'PENDING',
  `attempts` int NOT NULL DEFAULT 0,
  `next_attempt_at` datetime(6) NOT NULL,
  `last_error_code` varchar(80) DEFAULT NULL,
  `last_error_message` varchar(500) DEFAULT NULL,
  `journal_entry_id` bigint DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `created_by` varchar(150) DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL,
  `posted_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_pr_source` (`company_id`, `source_module`, `source_document_id`,
                             `source_event_type`, `source_version`),
  KEY `idx_pr_due` (`status`, `next_attempt_at`),
  KEY `idx_pr_company_status` (`company_id`, `status`, `created_at`),
  CONSTRAINT `fk_pr_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`),
  CONSTRAINT `fk_pr_journal_entry`
    FOREIGN KEY (`company_id`, `journal_entry_id`) REFERENCES `journal_entries` (`company_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
