-- V17 (2026-12-04) -- Bitacora general (auditoria T-01 / F1-02), acordada
-- con el usuario antes de C3.
--
-- Un registro por accion: quien, cuando, desde que IP, que hizo, sobre que
-- registro, y que cambio (solo los campos de negocio que cambiaron, en JSON).
--
-- Reglas de diseno pedidas por el usuario (2026-12-04):
--  1. Tabla aislada y sin llaves foraneas hacia tablas operativas: no frena
--     las escrituras del negocio y se puede archivar o particionar sola.
--     company_id / user_id se guardan como valores, con el correo del usuario
--     copiado (si el usuario se borra, la bitacora sigue diciendo quien fue).
--  2. changes_json limpio: solo campos de negocio, sin version, fechas
--     tecnicas, hashes ni tokens; en una edicion, solo lo que cambio.
--  3. Solo insercion: el backend no tiene ninguna ruta para editar ni borrar
--     (AuditLogWriter solo hace INSERT; AuditLogAppendOnlyTest lo vigila).
--     En la nube, ademas, el usuario de la aplicacion recibira solo
--     INSERT/SELECT sobre esta tabla.
--  4. Lista para retencion: occurred_at va en la llave primaria para poder
--     particionar por ano (PARTITION BY RANGE (YEAR(occurred_at))) o mover
--     los anos viejos a almacenamiento frio sin tocar la operacion diaria;
--     todas las consultas filtran por company_id + rango de occurred_at.
CREATE TABLE `audit_logs` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `occurred_at` datetime(6) NOT NULL,
  `company_id` bigint DEFAULT NULL,
  `user_id` bigint DEFAULT NULL,
  `user_email` varchar(150) DEFAULT NULL,
  `action` varchar(30) NOT NULL,
  `entity_type` varchar(40) NOT NULL,
  `entity_id` varchar(64) DEFAULT NULL,
  `entity_label` varchar(150) DEFAULT NULL,
  `summary` varchar(255) DEFAULT NULL,
  `changes_json` json DEFAULT NULL,
  `reason` varchar(500) DEFAULT NULL,
  `ip` varchar(45) DEFAULT NULL,
  `request_id` varchar(64) DEFAULT NULL,
  PRIMARY KEY (`id`, `occurred_at`),
  KEY `idx_audit_company_time` (`company_id`, `occurred_at`),
  KEY `idx_audit_company_entity` (`company_id`, `entity_type`, `entity_id`, `occurred_at`),
  KEY `idx_audit_company_user` (`company_id`, `user_id`, `occurred_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
