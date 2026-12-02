-- V11 (2026-12-01) -- Bloque B, B4 de la auditoria (F1-12): llaves foraneas
-- compuestas por compania.
--
-- Hasta aqui solo journal_entry_items (V1) y journal_entry_history (V8)
-- amarraban sus referencias a la MISMA compania con (company_id, x_id). El
-- resto de tablas usaba FKs simples (x_id -> id): la base aceptaba, por
-- ejemplo, un impuesto de la compania A apuntando a una cuenta de la B; lo
-- frenaba solo el servicio. Desde esta version la base lo rechaza.
--
-- Cada FK simple se reemplaza por (company_id, x_id) -> padre (company_id, id).
-- Si x_id es NULL, MySQL no verifica la FK: los campos opcionales siguen
-- siendo opcionales. Todas quedan RESTRICT, igual que las que reemplazan.
--
-- Diagnostico previo (sql/2026-12-01_b4_diagnostico_fk_compuestas.sql) en la
-- base local: 0 referencias cruzadas en las 16 columnas.
--
-- user_roles -> roles NO entra aqui: los roles globales (company_id NULL)
-- impiden la FK compuesta; se resuelve en V12 (roles por compania).

-- 1) Unico (company_id, id) que faltaba en document_types (los demas padres
--    ya lo tienen desde V1).
ALTER TABLE `document_types`
  ADD UNIQUE KEY `uk_document_types_company_id` (`company_id`, `id`);

-- 2) account_opening_balances
ALTER TABLE `account_opening_balances`
  DROP FOREIGN KEY `fk_opening_balance_account`,
  DROP FOREIGN KEY `fk_opening_balance_third_party`,
  DROP FOREIGN KEY `fk_opening_balance_cost_center`;
ALTER TABLE `account_opening_balances`
  ADD CONSTRAINT `fk_opening_balance_tenant_account`
      FOREIGN KEY (`company_id`, `account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  ADD CONSTRAINT `fk_opening_balance_tenant_third_party`
      FOREIGN KEY (`company_id`, `third_party_id`) REFERENCES `third_parties` (`company_id`, `id`),
  ADD CONSTRAINT `fk_opening_balance_tenant_cost_center`
      FOREIGN KEY (`company_id`, `cost_center_id`) REFERENCES `cost_centers` (`company_id`, `id`);

-- 3) accounting_periods
ALTER TABLE `accounting_periods`
  DROP FOREIGN KEY `fk_period_gain_account`,
  DROP FOREIGN KEY `fk_period_loss_account`,
  DROP FOREIGN KEY `fk_period_closing_entry`;
ALTER TABLE `accounting_periods`
  ADD CONSTRAINT `fk_period_tenant_gain_account`
      FOREIGN KEY (`company_id`, `gain_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  ADD CONSTRAINT `fk_period_tenant_loss_account`
      FOREIGN KEY (`company_id`, `loss_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  ADD CONSTRAINT `fk_period_tenant_closing_entry`
      FOREIGN KEY (`company_id`, `closing_entry_id`) REFERENCES `journal_entries` (`company_id`, `id`);

-- 4) chart_of_accounts.parent_id (jerarquia dentro de la misma compania)
ALTER TABLE `chart_of_accounts`
  DROP FOREIGN KEY `FKt1046gd7mgo0v7rdnh6aa3per`;
ALTER TABLE `chart_of_accounts`
  ADD CONSTRAINT `fk_coa_tenant_parent`
      FOREIGN KEY (`company_id`, `parent_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`);

-- 5) cost_centers.parent_id
ALTER TABLE `cost_centers`
  DROP FOREIGN KEY `FK4x55atfitrh24udywpby5v8g6`;
ALTER TABLE `cost_centers`
  ADD CONSTRAINT `fk_cost_center_tenant_parent`
      FOREIGN KEY (`company_id`, `parent_id`) REFERENCES `cost_centers` (`company_id`, `id`);

-- 6) document_types.default_account_id
ALTER TABLE `document_types`
  DROP FOREIGN KEY `FK5ctnyepctruo9yldq2b1joem9`;
ALTER TABLE `document_types`
  ADD CONSTRAINT `fk_document_type_tenant_default_account`
      FOREIGN KEY (`company_id`, `default_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`);

-- 7) journal_entries: tipo de documento y enlaces de reverso (V9)
ALTER TABLE `journal_entries`
  DROP FOREIGN KEY `FKdd3jfww8osh3sntnbf10xsm7`,
  DROP FOREIGN KEY `fk_journal_entries_reversal_entry`,
  DROP FOREIGN KEY `fk_journal_entries_reversal_of`;
ALTER TABLE `journal_entries`
  ADD CONSTRAINT `fk_journal_entries_tenant_document_type`
      FOREIGN KEY (`company_id`, `document_type_id`) REFERENCES `document_types` (`company_id`, `id`),
  ADD CONSTRAINT `fk_journal_entries_tenant_reversal_entry`
      FOREIGN KEY (`company_id`, `reversal_entry_id`) REFERENCES `journal_entries` (`company_id`, `id`),
  ADD CONSTRAINT `fk_journal_entries_tenant_reversal_of`
      FOREIGN KEY (`company_id`, `reversal_of_id`) REFERENCES `journal_entries` (`company_id`, `id`);

-- 8) taxes.account_id
ALTER TABLE `taxes`
  DROP FOREIGN KEY `FK4bcxydu26tx635cwt52w1h8ao`;
ALTER TABLE `taxes`
  ADD CONSTRAINT `fk_tax_tenant_account`
      FOREIGN KEY (`company_id`, `account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`);

-- 9) third_parties.cost_center_id
ALTER TABLE `third_parties`
  DROP FOREIGN KEY `fk_third_parties_cost_center`;
ALTER TABLE `third_parties`
  ADD CONSTRAINT `fk_third_parties_tenant_cost_center`
      FOREIGN KEY (`company_id`, `cost_center_id`) REFERENCES `cost_centers` (`company_id`, `id`);

-- 10) t_companies: cuentas de ganancia/perdida por defecto (su company_id es
--     la propia llave primaria).
ALTER TABLE `t_companies`
  DROP FOREIGN KEY `fk_company_default_gain_account`,
  DROP FOREIGN KEY `fk_company_default_loss_account`;
ALTER TABLE `t_companies`
  ADD CONSTRAINT `fk_company_tenant_default_gain_account`
      FOREIGN KEY (`company_id`, `default_gain_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`),
  ADD CONSTRAINT `fk_company_tenant_default_loss_account`
      FOREIGN KEY (`company_id`, `default_loss_account_id`) REFERENCES `chart_of_accounts` (`company_id`, `id`);
