package com.erp.erp_cloud;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C6 paso 1: every month marked as summarized (balances_built_at) holds
 * exactly the ledger's debits and credits per account x third party x cost
 * center, and only closed months carry the mark.
 */
@Tag("integration")
@SpringBootTest
class PeriodBalancesIntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V22: el resumen de cada mes marcado coincide con el libro")
    void summaryMatchesLedgerForEveryMarkedMonth() {
        Integer mismatches = jdbc.queryForObject("""
                SELECT COUNT(*) FROM (
                  SELECT company_id, year, month, account_id, third_party_id, cost_center_id,
                         SUM(debit) AS d, SUM(credit) AS c
                  FROM (
                    SELECT b.company_id, b.year, b.month, b.account_id, b.third_party_id, b.cost_center_id,
                           b.debit, b.credit
                    FROM account_period_balances b
                    UNION ALL
                    SELECT p.company_id, p.year, p.month, i.account_id, i.third_party_id, i.cost_center_id,
                           -i.debit, -i.credit
                    FROM accounting_periods p
                    JOIN journal_entries je
                      ON je.company_id = p.company_id AND je.is_active = 1
                     AND je.entry_date >= MAKEDATE(p.year, 1) + INTERVAL (p.month - 1) MONTH
                     AND je.entry_date <  MAKEDATE(p.year, 1) + INTERVAL p.month MONTH
                    JOIN journal_entry_items i
                      ON i.company_id = je.company_id AND i.journal_entry_id = je.id
                    WHERE p.balances_built_at IS NOT NULL
                  ) x
                  GROUP BY company_id, year, month, account_id, third_party_id, cost_center_id
                  HAVING d <> 0 OR c <> 0
                ) diff
                """, Integer.class);
        Integer summaryOfUnmarkedMonths = jdbc.queryForObject("""
                SELECT COUNT(*) FROM account_period_balances b
                WHERE NOT EXISTS (SELECT 1 FROM accounting_periods p
                                  WHERE p.company_id = b.company_id AND p.year = b.year
                                    AND p.month = b.month AND p.balances_built_at IS NOT NULL)
                """, Integer.class);
        Integer openMonthsMarked = jdbc.queryForObject(
                "SELECT COUNT(*) FROM accounting_periods WHERE is_open = 1 AND balances_built_at IS NOT NULL",
                Integer.class);
        assertThat(mismatches).isZero();
        assertThat(summaryOfUnmarkedMonths).isZero();
        assertThat(openMonthsMarked).isZero();
    }
}
