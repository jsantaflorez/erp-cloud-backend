-- V23 (2026-12-06) -- C7 (auditoria F2-10): tablas hijas de terceros.
-- Decidido con el usuario:
--  * Roles: 5 fijos (CUSTOMER Cliente, SUPPLIER Proveedor, EMPLOYEE Empleado,
--    PARTNER Socio/Accionista, OTHER Otro), varios por tercero. Los terceros
--    existentes quedan sin rol hasta que alguien los marque.
--  * Responsabilidades fiscales (RUT casilla 53): catalogo cerrado POR PAIS.
--    Se siembran las de Colombia; otro pais agrega sus filas sin tocar codigo.
--  * Direcciones: la direccion y ciudad actuales pasan a ser la PRINCIPAL;
--    se pueden agregar de Facturacion y de Entrega. third_parties.address y
--    city_id se conservan como copia de la principal (certificados, reportes).

CREATE TABLE `third_party_roles` (
  `company_id` bigint NOT NULL,
  `third_party_id` bigint NOT NULL,
  `role` varchar(20) NOT NULL,
  PRIMARY KEY (`company_id`, `third_party_id`, `role`),
  KEY `idx_tp_roles_role` (`company_id`, `role`),
  CONSTRAINT `fk_tp_roles_tp` FOREIGN KEY (`company_id`, `third_party_id`)
    REFERENCES `third_parties` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `chk_tp_roles_role` CHECK (`role` IN ('CUSTOMER','SUPPLIER','EMPLOYEE','PARTNER','OTHER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `fiscal_responsibilities` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `country_iso2` char(2) NOT NULL,
  `code` varchar(10) NOT NULL,
  `name` varchar(150) NOT NULL,
  `active` tinyint(1) NOT NULL DEFAULT 1,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_fiscal_resp_country_code` (`country_iso2`, `code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO `fiscal_responsibilities` (`country_iso2`, `code`, `name`) VALUES
  ('CO', 'O-13', 'Gran contribuyente'),
  ('CO', 'O-15', 'Autorretenedor'),
  ('CO', 'O-23', 'Agente de retención IVA'),
  ('CO', 'O-47', 'Régimen simple de tributación'),
  ('CO', 'R-99-PN', 'No aplica – Otros');

CREATE TABLE `third_party_fiscal_responsibilities` (
  `company_id` bigint NOT NULL,
  `third_party_id` bigint NOT NULL,
  `responsibility_id` bigint NOT NULL,
  PRIMARY KEY (`company_id`, `third_party_id`, `responsibility_id`),
  KEY `idx_tp_fr_resp` (`responsibility_id`),
  CONSTRAINT `fk_tp_fr_tp` FOREIGN KEY (`company_id`, `third_party_id`)
    REFERENCES `third_parties` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `fk_tp_fr_resp` FOREIGN KEY (`responsibility_id`) REFERENCES `fiscal_responsibilities` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `third_party_addresses` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `company_id` bigint NOT NULL,
  `third_party_id` bigint NOT NULL,
  `address_type` varchar(20) NOT NULL,
  `address` varchar(200) DEFAULT NULL,
  `city_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_tp_address_type` (`company_id`, `third_party_id`, `address_type`),
  KEY `fk_tp_addr_city` (`city_id`),
  CONSTRAINT `fk_tp_addr_tp` FOREIGN KEY (`company_id`, `third_party_id`)
    REFERENCES `third_parties` (`company_id`, `id`) ON DELETE CASCADE,
  CONSTRAINT `fk_tp_addr_city` FOREIGN KEY (`city_id`) REFERENCES `cities` (`id`),
  CONSTRAINT `chk_tp_addr_type` CHECK (`address_type` IN ('MAIN','BILLING','SHIPPING'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO `third_party_addresses` (`company_id`, `third_party_id`, `address_type`, `address`, `city_id`)
SELECT `company_id`, `id`, 'MAIN', NULLIF(TRIM(`address`), ''), `city_id`
FROM `third_parties`;
