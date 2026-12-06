package com.erp.erp_cloud;

import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.repository.JournalEntryRepository;
import com.erp.erp_cloud.service.AccountPeriodBalanceService;
import com.erp.erp_cloud.service.AccountPeriodBalanceService.Split;
import com.erp.erp_cloud.service.reports.financial.ReportRows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C6 paso 2: for every company and every month start with movements, the
 * opening balances read as "summary + live tail" are exactly the ones read
 * fully live (the old way).
 */
@Tag("integration")
@SpringBootTest
@Transactional
class PeriodBalancesReadIntegrationTest {

    private static final LocalDate EVER = LocalDate.of(1900, 1, 1);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private AccountPeriodBalanceService periodBalances;
    @Autowired private ChartOfAccountsRepository accounts;
    @Autowired private JournalEntryRepository entries;

    @Test
    @DisplayName("Saldos iniciales: resumen + tramo en vivo = todo en vivo")
    void summaryPlusLiveEqualsFullyLive() {
        List<Map<String, Object>> cases = jdbc.queryForList("""
                SELECT DISTINCT company_id,
                       DATE_ADD(DATE_SUB(entry_date, INTERVAL DAYOFMONTH(entry_date) - 1 DAY), INTERVAL 1 MONTH) AS d
                FROM journal_entries WHERE is_active = 1
                """);
        int checked = 0;
        for (Map<String, Object> c : cases) {
            Long companyId = ((Number) c.get("company_id")).longValue();
            LocalDate start = ((java.sql.Date) c.get("d")).toLocalDate();
            Split split = periodBalances.split(companyId, start);

            List<Object[]> opening = ReportRows.merge(
                    split.untilIdx() > 0 ? periodBalances.summaries().openingBalances(companyId, split.untilIdx()) : List.of(),
                    accounts.getOpeningBalances(companyId, split.liveFrom(), start), 1, 1);
            assertThat(byKey(opening, 1, 1))
                    .as("getOpeningBalances company %s before %s", companyId, start)
                    .isEqualTo(byKey(accounts.getOpeningBalances(companyId, EVER, start), 1, 1));

            List<Object[]> balances = ReportRows.merge(
                    split.untilIdx() > 0 ? periodBalances.summaries().accountBalances(companyId, split.untilIdx()) : List.of(),
                    entries.getAccountBalancesAsOfDate(companyId, split.liveFrom(), start.minusDays(1)), 2, 2, 3);
            assertThat(byKey(balances, 1, 2, 3))
                    .as("getAccountBalancesAsOfDate company %s as of %s", companyId, start.minusDays(1))
                    .isEqualTo(byKey(entries.getAccountBalancesAsOfDate(companyId, EVER, start.minusDays(1)), 1, 2, 3));
            // C6 paso 3: cost center and third party openings (all accounts, no filter).
            List<Object[]> cc = ReportRows.merge(
                    split.untilIdx() > 0 ? periodBalances.summaries().costCenterOpeningBalances(
                            companyId, split.untilIdx(), "0", "99999999999", null) : List.of(),
                    entries.getCostCenterOpeningBalances(companyId, split.liveFrom(), start, "0", "99999999999", null), 2, 2);
            assertThat(byKey(cc, 2, 2))
                    .as("getCostCenterOpeningBalances company %s before %s", companyId, start)
                    .isEqualTo(byKey(entries.getCostCenterOpeningBalances(companyId, EVER, start, "0", "99999999999", null), 2, 2));

            List<Object[]> tp = ReportRows.merge(
                    split.untilIdx() > 0 ? periodBalances.summaries().thirdPartyOpeningBalances(
                            companyId, split.untilIdx(), "0", "99999999999", null) : List.of(),
                    entries.getThirdPartyOpeningBalances(companyId, split.liveFrom(), start, "0", "99999999999", null), 8, 8);
            assertThat(byKey(tp, 8, 8))
                    .as("getThirdPartyOpeningBalances company %s before %s", companyId, start)
                    .isEqualTo(byKey(entries.getThirdPartyOpeningBalances(companyId, EVER, start, "0", "99999999999", null), 8, 8));
            checked++;
        }
        assertThat(checked).isEqualTo(cases.size());
    }

    /** code -> "value|value" with amounts normalized to 2 decimals; zero rows dropped. */
    private static Map<String, String> byKey(List<Object[]> rows, int keyCount, int... amountCols) {
        Map<String, String> out = new TreeMap<>();
        for (Object[] r : rows) {
            StringBuilder v = new StringBuilder();
            boolean allZero = true;
            for (int col : amountCols) {
                BigDecimal a = r[col] == null ? BigDecimal.ZERO : (BigDecimal) r[col];
                allZero &= a.signum() == 0;
                v.append(a.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()).append('|');
            }
            if (!allZero) {
                out.put(String.valueOf(r[0]), v.toString());
            }
        }
        return out;
    }
}
