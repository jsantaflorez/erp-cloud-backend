-- V30 (2026-12-23) -- Facturacion electronica, Fase 2A paso 4: documento de
-- venta (factura, nota credito, nota debito), aun sin conexion con la DIAN.
-- Esquema aprobado por el usuario el 2026-12-23 con tres verificaciones:
--  1. UNIQUE (company_id, kind, prefix, number) no bloquea borradores: en
--     borrador number es NULL y MySQL admite varios NULL en un indice unico.
--     Cliente, resolucion, documento referenciado, certificado, asiento,
--     producto, cuenta e impuesto se amarran con FK COMPUESTAS
--     (company_id, id): nunca pueden apuntar a datos de otra empresa.
--  2. Precio unitario y cantidad con 6 decimales; valores en pesos con 2.
--     Retenciones informativas con tipo, codigo DIAN, base, tarifa y valor.
--  3. version para concurrencia (bloqueo optimista); el numero se asigna al
--     emitir, bajo bloqueo de la resolucion activa (NumberingService).
-- Un documento emitido no se edita: se corrige con nota credito o debito.

CREATE TABLE `sales_documents` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `kind` varchar(2) NOT NULL,
  `status` varchar(15) NOT NULL DEFAULT 'DRAFT',
  `resolution_id` bigint DEFAULT NULL,
  `prefix` varchar(4) DEFAULT NULL,
  `number` bigint DEFAULT NULL,
  `issue_at` datetime(6) DEFAULT NULL,
  `due_date` date DEFAULT NULL,
  `customer_id` bigint NOT NULL,
  `payment_form` varchar(1) NOT NULL DEFAULT '1',
  `payment_means_code` varchar(5) NOT NULL DEFAULT '10',
  `currency` char(3) NOT NULL DEFAULT 'COP',
  `notes` varchar(1000) DEFAULT NULL,
  `line_extension_amount` decimal(18,2) NOT NULL DEFAULT 0.00,
  `allowance_total` decimal(18,2) NOT NULL DEFAULT 0.00,
  `charge_total` decimal(18,2) NOT NULL DEFAULT 0.00,
  `tax_exclusive_amount` decimal(18,2) NOT NULL DEFAULT 0.00,
  `tax_total` decimal(18,2) NOT NULL DEFAULT 0.00,
  `payable_amount` decimal(18,2) NOT NULL DEFAULT 0.00,
  `referenced_document_id` bigint DEFAULT NULL,
  `correction_concept_code` varchar(2) DEFAULT NULL,
  `cufe_cude` varchar(96) DEFAULT NULL,
  `certificate_id` bigint DEFAULT NULL,
  `channel_used` varchar(20) DEFAULT NULL,
  `journal_entry_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT 0,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sales_documents_company_id` (`company_id`, `id`),
  UNIQUE KEY `uk_sales_documents_number` (`company_id`, `kind`, `prefix`, `number`),
  UNIQUE KEY `uk_sales_documents_cufe` (`cufe_cude`),
  KEY `idx_sales_documents_status` (`company_id`, `status`),
  KEY `idx_sales_documents_customer` (`company_id`, `customer_id`),
  KEY `idx_sales_documents_resolution` (`company_id`, `resolution_id`),
  KEY `idx_sales_documents_reference` (`company_id`, `referenced_document_id`),
  KEY `idx_sales_documents_certificate` (`company_id`, `certificate_id`),
  KEY `idx_sales_documents_journal` (`company_id`, `journal_entry_id`),
  CONSTRAINT `fk_sales_documents_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sales_documents_customer` FOREIGN KEY (`company_id`, `customer_id`) REFERENCES `third_parties` (`company_id`, `id`),
  CONSTRAINT `fk_sales_documents_resolution` FOREIGN KEY (`company_id`, `resolution_id`) REFERENCES `numbering_resolutions` (`company_id`, `id`),
  CONSTRAINT `fk_sales_documents_reference` FOREIGN KEY (`company_id`, `referenced_document_id`) REFERENCES `sales_documents` (`company_id`, `id`),
  CONSTRAINT `fk_sales_documents_certificate` FOREIGN KEY (`company_id`, `certificate_id`) REFERENCES `billing_certificates` (`company_id`, `id`),
  CONSTRAINT `fk_sales_documents_journal` FOREIGN KEY (`company_id`, `journal_entry_id`) REFERENCES `journal_entries` (`company_id`, `id`),
  CONSTRAINT `chk_sales_documents_kind` CHECK (`kind` IN ('FV','NC','ND')),
  CONSTRAINT `chk_sales_documents_status` CHECK (`status` IN ('DRAFT','ISSUED','SENT','ACCEPTED','REJECTED','CONTINGENCY')),
  CONSTRAINT `chk_sales_documents_numbered` CHECK (`status` = 'DRAFT' OR (`number` IS NOT NULL AND `prefix` IS NOT NULL AND `issue_at` IS NOT NULL)),
  CONSTRAINT `chk_sales_documents_draft_unnumbered` CHECK (`status` <> 'DRAFT' OR `number` IS NULL),
  CONSTRAINT `chk_sales_documents_invoice_resolution` CHECK (`kind` <> 'FV' OR `status` = 'DRAFT' OR `resolution_id` IS NOT NULL),
  CONSTRAINT `chk_sales_documents_payment_form` CHECK (`payment_form` IN ('1','2')),
  CONSTRAINT `chk_sales_documents_credit_due` CHECK (`payment_form` = '1' OR `due_date` IS NOT NULL),
  CONSTRAINT `chk_sales_documents_reference_kind` CHECK (`kind` <> 'FV' OR `referenced_document_id` IS NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sales_document_lines` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `document_id` bigint NOT NULL,
  `line_no` int NOT NULL,
  `product_id` bigint DEFAULT NULL,
  `description` varchar(500) NOT NULL,
  `unit_code` varchar(10) NOT NULL DEFAULT '94',
  `quantity` decimal(18,6) NOT NULL,
  `unit_price` decimal(20,6) NOT NULL,
  `discount_amount` decimal(18,2) NOT NULL DEFAULT 0.00,
  `line_extension_amount` decimal(18,2) NOT NULL,
  `revenue_account_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sales_document_lines_company_id` (`company_id`, `id`),
  UNIQUE KEY `uk_sales_document_lines_no` (`company_id`, `document_id`, `line_no`),
  KEY `idx_sales_document_lines_product` (`company_id`, `product_id`),
  KEY `idx_sales_document_lines_account` (`company_id`, `revenue_account_id`),
  CONSTRAINT `fk_sales_document_lines_document` FOREIGN KEY (`company_id`, `document_id`) REFERENCES `sales_documents` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sales_document_lines_product` FOREIGN KEY (`company_id`, `product_id`) REFERENCES `products` (`company_id`, `id`),
  CONSTRAINT `fk_sales_document_lines_account` FOREIGN KEY (`company_id`, `revenue_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  CONSTRAINT `chk_sales_document_lines_qty` CHECK (`quantity` > 0),
  CONSTRAINT `chk_sales_document_lines_price` CHECK (`unit_price` >= 0),
  CONSTRAINT `chk_sales_document_lines_discount` CHECK (`discount_amount` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sales_document_line_taxes` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `line_id` bigint NOT NULL,
  `tax_id` bigint DEFAULT NULL,
  `dian_tax_code` varchar(4) NOT NULL,
  `rate` decimal(10,4) NOT NULL,
  `taxable_amount` decimal(18,2) NOT NULL,
  `tax_amount` decimal(18,2) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_sales_line_taxes_line` (`company_id`, `line_id`),
  KEY `idx_sales_line_taxes_tax` (`company_id`, `tax_id`),
  CONSTRAINT `fk_sales_line_taxes_line` FOREIGN KEY (`company_id`, `line_id`) REFERENCES `sales_document_lines` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sales_line_taxes_tax` FOREIGN KEY (`company_id`, `tax_id`) REFERENCES `taxes` (`company_id`, `id`),
  CONSTRAINT `chk_sales_line_taxes_rate` CHECK (`rate` >= 0),
  CONSTRAINT `chk_sales_line_taxes_amounts` CHECK (`taxable_amount` >= 0 AND `tax_amount` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `sales_document_withholdings` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `document_id` bigint NOT NULL,
  `withholding_type` varchar(15) NOT NULL,
  `dian_tax_code` varchar(4) NOT NULL,
  `tax_id` bigint DEFAULT NULL,
  `taxable_amount` decimal(18,2) NOT NULL,
  `rate` decimal(10,4) NOT NULL,
  `amount` decimal(18,2) NOT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_sales_withholdings_document` (`company_id`, `document_id`),
  KEY `idx_sales_withholdings_tax` (`company_id`, `tax_id`),
  CONSTRAINT `fk_sales_withholdings_document` FOREIGN KEY (`company_id`, `document_id`) REFERENCES `sales_documents` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `fk_sales_withholdings_tax` FOREIGN KEY (`company_id`, `tax_id`) REFERENCES `taxes` (`company_id`, `id`),
  CONSTRAINT `chk_sales_withholdings_type` CHECK (`withholding_type` IN ('RETEFUENTE','RETEIVA','RETEICA')),
  CONSTRAINT `chk_sales_withholdings_amounts` CHECK (`taxable_amount` >= 0 AND `rate` >= 0 AND `amount` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
