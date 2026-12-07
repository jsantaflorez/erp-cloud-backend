-- V26 (2026-12-07) -- Alta de empresas, paso 2. Decidido con el usuario:
-- crear empresas es de la PLATAFORMA, no de una empresa, y queda solo para el
-- dueno / soporte tecnico con una marca global en el usuario, fuera de los
-- perfiles por empresa. Nadie la tiene por defecto; se asigna a mano:
--   UPDATE users SET platform_admin = 1 WHERE email = '...';
ALTER TABLE `users`
  ADD COLUMN `platform_admin` tinyint(1) NOT NULL DEFAULT 0;
