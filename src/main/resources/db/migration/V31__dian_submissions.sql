-- V31 (2026-12-28) -- Facturacion electronica, paso 5.4: intentos de envio a la
-- DIAN, consecutivo de archivos y ubicacion del XML firmado. Solo agrega.
-- Esquema aprobado por el usuario el 2026-12-28, con tres confirmaciones:
--  1. UNIQUE (company_id, document_id, attempt): un intento por numero.
--  2. Indice de consulta por track_id (ZipKey de la DIAN).
--  3. Las rutas de Cloud Storage empiezan por company/<company_id>/ (CHECK aqui
--     y validacion en el backend antes de leer o escribir; diseno 5.2).
-- El XML firmado y las respuestas de la DIAN viven en Cloud Storage, no aqui.

-- 1. Un intento de envio o de consulta por fila (base de metricas y reenvios).
CREATE TABLE `dian_submissions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `document_id` bigint NOT NULL,
  `attempt` int NOT NULL,
  `channel` varchar(20) NOT NULL,
  `environment` varchar(15) NOT NULL,
  `operation` varchar(15) NOT NULL,
  `zip_name` varchar(40) DEFAULT NULL,
  `track_id` varchar(100) DEFAULT NULL,
  `sent_at` datetime(6) NOT NULL,
  `duration_ms` int DEFAULT NULL,
  `outcome` varchar(20) NOT NULL,
  `status_code` varchar(10) DEFAULT NULL,
  `status_message` varchar(1000) DEFAULT NULL,
  `errors_text` text DEFAULT NULL,
  `response_object` varchar(512) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `created_by` bigint DEFAULT NULL,
  `updated_by` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_dian_submissions_attempt` (`company_id`, `document_id`, `attempt`),
  KEY `idx_dian_submissions_track` (`track_id`),
  KEY `idx_dian_submissions_sent` (`company_id`, `sent_at`),
  CONSTRAINT `fk_dian_submissions_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_dian_submissions_document` FOREIGN KEY (`company_id`, `document_id`) REFERENCES `sales_documents` (`company_id`, `id`),
  CONSTRAINT `chk_dian_submissions_attempt` CHECK (`attempt` >= 1),
  CONSTRAINT `chk_dian_submissions_channel` CHECK (`channel` IN ('DIAN_DIRECT','PROVIDER')),
  CONSTRAINT `chk_dian_submissions_environment` CHECK (`environment` IN ('HABILITACION','PRODUCCION')),
  CONSTRAINT `chk_dian_submissions_operation` CHECK (`operation` IN ('SEND_TEST_SET','SEND_BILL','GET_STATUS')),
  CONSTRAINT `chk_dian_submissions_outcome` CHECK (`outcome` IN ('ACCEPTED','REJECTED','IN_PROCESS','TRANSPORT_ERROR','SERVICE_ERROR')),
  CONSTRAINT `chk_dian_submissions_object` CHECK (`response_object` IS NULL OR `response_object` LIKE CONCAT('company/', `company_id`, '/%'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 2. Consecutivo de archivos enviados (Anexo 6.5.7): por empresa y ano, arranca
--    en 1 cada 1 de enero, 8 digitos hexadecimales (hasta FFFFFFFF). Se asigna
--    con bloqueo de la fila, como la numeracion.
CREATE TABLE `billing_file_counters` (
  `company_id` bigint NOT NULL,
  `year` int NOT NULL,
  `next_value` bigint NOT NULL DEFAULT 1,
  PRIMARY KEY (`company_id`, `year`),
  CONSTRAINT `fk_billing_file_counters_company` FOREIGN KEY (`company_id`) REFERENCES `t_companies` (`company_id`) ON DELETE CASCADE,
  CONSTRAINT `chk_billing_file_counters_range` CHECK (`next_value` BETWEEN 1 AND 4294967296)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 3. El documento guarda el nombre de su XML (se asigna una vez al firmar; un
--    reenvio usa el mismo nombre y el mismo XML), la ruta del XML firmado y
--    cuando lo valido la DIAN.
ALTER TABLE `sales_documents`
  ADD COLUMN `xml_file_name` varchar(40) DEFAULT NULL AFTER `cufe_cude`,
  ADD COLUMN `signed_xml_object` varchar(512) DEFAULT NULL AFTER `xml_file_name`,
  ADD COLUMN `dian_validated_at` datetime(6) DEFAULT NULL AFTER `signed_xml_object`,
  ADD CONSTRAINT `chk_sales_documents_xml_object` CHECK (`signed_xml_object` IS NULL OR `signed_xml_object` LIKE CONCAT('company/', `company_id`, '/%'));
