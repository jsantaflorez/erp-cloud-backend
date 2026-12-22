-- V29 (2026-12-22) -- Facturacion electronica, Fase 2A paso 3: configuracion
-- base. Esquema aprobado por el usuario el 2026-12-21 (diseno en
-- claude/diseno-facturacion-electronica-fase2.md, seccion 4.1):
--  * billing_plans: catalogo de planes de la plataforma (topes por documentos
--    ACEPTADOS por la DIAN, politica de excedente y dias de gracia). Sin
--    planes sembrados: los precios todavia no estan definidos.
--  * billing_settings: una fila por empresa (ambiente, canal, software,
--    plan vigente, cambio de plan programado y gracia). Secretos (PIN,
--    certificado, clave tecnica) NUNCA aqui: solo el NOMBRE del secreto en
--    Secret Manager.
--  * billing_certificates: N por empresa para rotar sin cortes; una sola
--    ACTIVE por empresa (columna generada + indice unico).
--  * numbering_resolutions: N por empresa; una sola ACTIVE por empresa +
--    tipo + prefijo (columna generada + indice unico); la siguiente se
--    prepara como PENDING.
--  * products: catalogo ligero (sin inventario; tracks_inventory queda en 0
--    hasta que exista un modulo de inventario disenado desde cero).

CREATE TABLE `billing_plans` (
  `code` varchar(30) NOT NULL,
  `name` varchar(100) NOT NULL,
  `monthly_docs_limit` int NOT NULL,
  `overage_policy` varchar(15) NOT NULL,
  `grace_days` int NOT NULL DEFAULT 0,
  `active` tinyint(1) NOT NULL DEFAULT 1,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`code`),
  CONSTRAINT `chk_billing_plans_limit` CHECK (`monthly_docs_limit` >= 0),
  CONSTRAINT `chk_billing_plans_grace` CHECK (`grace_days` >= 0),
  CONSTRAINT `chk_billing_plans_overage` CHECK (`overage_policy` IN ('ALLOW_WARN','REQUIRE_UPGRADE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `billing_settings` (
  `company_id` bigint NOT NULL,
  `environment` varchar(20) NOT NULL DEFAULT 'HABILITACION',
  `channel` varchar(20) NOT NULL DEFAULT 'DIAN_DIRECT',
  `provider_code` varchar(30) DEFAULT NULL,
  `software_id` varchar(100) DEFAULT NULL,
  `software_pin_secret` varchar(255) DEFAULT NULL,
  `test_set_id` varchar(100) DEFAULT NULL,
  `sender_email` varchar(150) DEFAULT NULL,
  `invoicing_enabled` tinyint(1) NOT NULL DEFAULT 0,
  `enabled_at` datetime(6) DEFAULT NULL,
  `enabled_by` bigint DEFAULT NULL,
  `plan_code` varchar(30) DEFAULT NULL,
  `plan_valid_from` date DEFAULT NULL,
  `next_plan_code` varchar(30) DEFAULT NULL,
  `next_plan_from` date DEFAULT NULL,
  `grace_until` date DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`company_id`),
  KEY `fk_billing_settings_plan` (`plan_code`),
  KEY `fk_billing_settings_next_plan` (`next_plan_code`),
  CONSTRAINT `fk_billing_settings_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_billing_settings_plan` FOREIGN KEY (`plan_code`) REFERENCES `billing_plans` (`code`),
  CONSTRAINT `fk_billing_settings_next_plan` FOREIGN KEY (`next_plan_code`) REFERENCES `billing_plans` (`code`),
  CONSTRAINT `chk_billing_settings_env` CHECK (`environment` IN ('HABILITACION','PRODUCCION')),
  CONSTRAINT `chk_billing_settings_channel` CHECK (`channel` IN ('DIAN_DIRECT','PROVIDER')),
  CONSTRAINT `chk_billing_settings_provider` CHECK (`channel` <> 'PROVIDER' OR `provider_code` IS NOT NULL),
  CONSTRAINT `chk_billing_settings_next_plan` CHECK ((`next_plan_code` IS NULL) = (`next_plan_from` IS NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `billing_certificates` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `secret_name` varchar(255) NOT NULL,
  `subject` varchar(500) NOT NULL,
  `issuer` varchar(500) NOT NULL,
  `serial_number` varchar(100) NOT NULL,
  `valid_from` datetime(6) NOT NULL,
  `valid_to` datetime(6) NOT NULL,
  `status` varchar(15) NOT NULL DEFAULT 'PENDING',
  `active_marker` tinyint GENERATED ALWAYS AS (CASE WHEN `status` = 'ACTIVE' THEN 1 ELSE NULL END) STORED,
  `activated_at` datetime(6) DEFAULT NULL,
  `retired_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_billing_certificates_company_id` (`company_id`, `id`),
  UNIQUE KEY `uk_billing_certificates_one_active` (`company_id`, `active_marker`),
  KEY `idx_billing_certificates_valid_to` (`status`, `valid_to`),
  CONSTRAINT `fk_billing_certificates_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `chk_billing_certificates_status` CHECK (`status` IN ('PENDING','ACTIVE','RETIRED')),
  CONSTRAINT `chk_billing_certificates_dates` CHECK (`valid_from` < `valid_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `numbering_resolutions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `doc_kind` varchar(10) NOT NULL,
  `resolution_number` varchar(50) DEFAULT NULL,
  `resolution_date` date DEFAULT NULL,
  `prefix` varchar(4) NOT NULL DEFAULT '',
  `range_from` bigint NOT NULL,
  `range_to` bigint NOT NULL,
  `next_no` bigint NOT NULL,
  `valid_from` date NOT NULL,
  `valid_to` date NOT NULL,
  `technical_key_secret` varchar(255) DEFAULT NULL,
  `status` varchar(15) NOT NULL DEFAULT 'PENDING',
  `active_marker` tinyint GENERATED ALWAYS AS (CASE WHEN `status` = 'ACTIVE' THEN 1 ELSE NULL END) STORED,
  `version` int NOT NULL DEFAULT 0,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_numbering_resolutions_company_id` (`company_id`, `id`),
  UNIQUE KEY `uk_numbering_resolutions_range` (`company_id`, `doc_kind`, `prefix`, `range_from`),
  UNIQUE KEY `uk_numbering_resolutions_one_active` (`company_id`, `doc_kind`, `prefix`, `active_marker`),
  CONSTRAINT `fk_numbering_resolutions_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `chk_numbering_resolutions_kind` CHECK (`doc_kind` IN ('FV','NC','ND','DS')),
  CONSTRAINT `chk_numbering_resolutions_status` CHECK (`status` IN ('PENDING','ACTIVE','EXHAUSTED','EXPIRED','INACTIVE')),
  CONSTRAINT `chk_numbering_resolutions_range` CHECK (`range_from` <= `range_to`),
  CONSTRAINT `chk_numbering_resolutions_next` CHECK (`next_no` >= `range_from` AND `next_no` <= `range_to` + 1),
  CONSTRAINT `chk_numbering_resolutions_dates` CHECK (`valid_from` <= `valid_to`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `products` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `code` varchar(50) NOT NULL,
  `name` varchar(300) NOT NULL,
  `unit_code` varchar(10) NOT NULL DEFAULT '94',
  `standard_code` varchar(50) DEFAULT NULL,
  `default_tax_id` bigint DEFAULT NULL,
  `revenue_account_id` bigint DEFAULT NULL,
  `tracks_inventory` tinyint(1) NOT NULL DEFAULT 0,
  `active` tinyint(1) NOT NULL DEFAULT 1,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_products_company_id` (`company_id`, `id`),
  UNIQUE KEY `uk_products_company_code` (`company_id`, `code`),
  KEY `fk_products_tax` (`company_id`, `default_tax_id`),
  KEY `fk_products_account` (`company_id`, `revenue_account_id`),
  CONSTRAINT `fk_products_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_products_tax` FOREIGN KEY (`company_id`, `default_tax_id`) REFERENCES `taxes` (`company_id`, `id`),
  CONSTRAINT `fk_products_account` FOREIGN KEY (`company_id`, `revenue_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  CONSTRAINT `chk_products_no_inventory` CHECK (`tracks_inventory` = 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
