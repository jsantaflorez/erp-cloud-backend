-- B4 (2026-12-01) -- Diagnostico previo a las llaves foraneas compuestas.
-- SOLO LECTURA: no modifica nada. Ejecutar contra erpdb.
--
-- Cada fila "CRUCE" cuenta registros que apuntan a un dato de OTRA compania.
-- Deben ser 0; si alguno no lo es, la migracion V11 fallaria y hay que
-- corregir esos datos antes.
-- Las filas "INFO" son para el paso de roles (V12): cuantos roles globales
-- (company_id NULL) existen y cuantas asignaciones los usan.

SELECT 'CRUCE' AS tipo, 'account_opening_balances.account_id' AS referencia, COUNT(*) AS cantidad
FROM account_opening_balances x JOIN chart_of_accounts p ON p.id = x.account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'account_opening_balances.third_party_id', COUNT(*)
FROM account_opening_balances x JOIN third_parties p ON p.id = x.third_party_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'account_opening_balances.cost_center_id', COUNT(*)
FROM account_opening_balances x JOIN cost_centers p ON p.id = x.cost_center_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'accounting_periods.gain_account_id', COUNT(*)
FROM accounting_periods x JOIN chart_of_accounts p ON p.id = x.gain_account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'accounting_periods.loss_account_id', COUNT(*)
FROM accounting_periods x JOIN chart_of_accounts p ON p.id = x.loss_account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'accounting_periods.closing_entry_id', COUNT(*)
FROM accounting_periods x JOIN journal_entries p ON p.id = x.closing_entry_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'chart_of_accounts.parent_id', COUNT(*)
FROM chart_of_accounts x JOIN chart_of_accounts p ON p.id = x.parent_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'cost_centers.parent_id', COUNT(*)
FROM cost_centers x JOIN cost_centers p ON p.id = x.parent_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'document_types.default_account_id', COUNT(*)
FROM document_types x JOIN chart_of_accounts p ON p.id = x.default_account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'journal_entries.document_type_id', COUNT(*)
FROM journal_entries x JOIN document_types p ON p.id = x.document_type_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'journal_entries.reversal_entry_id', COUNT(*)
FROM journal_entries x JOIN journal_entries p ON p.id = x.reversal_entry_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'journal_entries.reversal_of_id', COUNT(*)
FROM journal_entries x JOIN journal_entries p ON p.id = x.reversal_of_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'taxes.account_id', COUNT(*)
FROM taxes x JOIN chart_of_accounts p ON p.id = x.account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'third_parties.cost_center_id', COUNT(*)
FROM third_parties x JOIN cost_centers p ON p.id = x.cost_center_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 't_companies.default_gain_account_id', COUNT(*)
FROM t_companies x JOIN chart_of_accounts p ON p.id = x.default_gain_account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 't_companies.default_loss_account_id', COUNT(*)
FROM t_companies x JOIN chart_of_accounts p ON p.id = x.default_loss_account_id
WHERE p.company_id <> x.company_id
UNION ALL
SELECT 'CRUCE', 'user_roles.role_id (rol de otra compania)', COUNT(*)
FROM user_roles x JOIN roles p ON p.id = x.role_id
WHERE p.company_id IS NOT NULL AND p.company_id <> x.company_id
UNION ALL
SELECT 'INFO', 'roles globales (company_id NULL)', COUNT(*)
FROM roles WHERE company_id IS NULL
UNION ALL
SELECT 'INFO', 'user_roles que usan un rol global', COUNT(*)
FROM user_roles x JOIN roles p ON p.id = x.role_id
WHERE p.company_id IS NULL
UNION ALL
SELECT 'INFO', CONCAT('rol global: ', r.code, ' (id ', r.id, ')'), COUNT(ur.id)
FROM roles r LEFT JOIN user_roles ur ON ur.role_id = r.id
WHERE r.company_id IS NULL
GROUP BY r.id, r.code;
