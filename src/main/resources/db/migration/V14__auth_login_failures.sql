-- V14 (2026-12-02) -- Bloque B, B5 de la auditoria (F1-26): bloqueo por
-- claves erradas por correo + IP, en lugar de bloquear la cuenta entera.
--
-- Hasta aqui 5 claves erradas bloqueaban la CUENTA 15 minutos desde
-- cualquier lugar (users.locked_until) y los errores nunca caducaban:
-- cualquiera que conociera el correo de un contador podia dejarlo sin
-- entrar. Ahora LoginAttemptService cuenta los errores aqui, por minuto:
--
--  - fail_key "ip|correo|ip": 5 errores en 15 min bloquean ese correo solo
--    desde esa IP.
--  - fail_key "account|correo": 30 errores en 60 min, desde cualquier IP,
--    bloquean el correo (ataque repartido en muchas IP).
--
-- fail_key es SHA-256 en hex: la tabla no guarda correos ni IP en claro.
-- Los errores fuera de la ventana dejan de contar y la aplicacion borra las
-- filas viejas.
CREATE TABLE `auth_login_failures` (
  `fail_key` char(64) NOT NULL,
  `window_start` bigint NOT NULL,
  `failures` int NOT NULL,
  PRIMARY KEY (`fail_key`, `window_start`),
  KEY `idx_auth_login_failures_window` (`window_start`)
) ENGINE=InnoDB DEFAULT CHARSET=ascii COLLATE=ascii_bin;
