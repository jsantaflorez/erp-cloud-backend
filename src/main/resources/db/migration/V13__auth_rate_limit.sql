-- V13 (2026-12-02) -- Bloque B, B5 de la auditoria (F1-26): contador del
-- limite de intentos de login compartido entre instancias.
--
-- Hasta aqui AuthRateLimitFilter guardaba los contadores en la memoria de
-- cada instancia: con dos instancias de Cloud Run el limite se duplicaba, y
-- por eso infra/terraform/run.tf fijaba max_instance_count = 1. Desde esta
-- version los contadores viven aqui (JdbcRateLimitStore).
--
--  - rl_key:       SHA-256 en hex de "ruta|ip" (la tabla nunca guarda la IP).
--  - window_start: minuto del intento (epoch en ms / 60000).
--  - hits:         intentos en ese minuto, aceptados o rechazados.
--
-- Las filas de mas de dos minutos se borran solas desde la aplicacion.
CREATE TABLE `auth_rate_limit` (
  `rl_key` char(64) NOT NULL,
  `window_start` bigint NOT NULL,
  `hits` int NOT NULL,
  PRIMARY KEY (`rl_key`, `window_start`),
  KEY `idx_auth_rate_limit_window` (`window_start`)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
