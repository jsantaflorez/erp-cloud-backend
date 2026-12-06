package com.erp.erp_cloud.service;

import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * C6 (2026-12-06, audit F2-07 / F1-07): monthly summary of the ledger.
 *
 * For every CLOSED month, account_period_balances holds the debits and credits
 * per account x third party x cost center, and accounting_periods.
 * balances_built_at marks the summary as complete. Reports (C6 paso 2) add up
 * the summarized months and only scan the open months live.
 *
 * The summary only speeds things up; it never decides a result. A month
 * without the mark is read live, so the rules are:
 *  - rebuild() when a month is closed (and December again after the
 *    year-end closing entry);
 *  - invalidate() when a month is reopened, and every time the ledger writes
 *    into a month (LedgerPostingService), which covers the system processes
 *    that post into closed months (year-end closing and its annulment).
 */
@Service
public class AccountPeriodBalanceService {

    private static final Logger log = LoggerFactory.getLogger(AccountPeriodBalanceService.class);

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;

    public AccountPeriodBalanceService(JdbcTemplate jdbc, EntityManager entityManager) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
    }

    /** Recomputes the month's summary from the ledger and marks it complete. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int rebuild(Long companyId, int year, int month) {
        // Pending JPA changes (e.g. a closing entry just posted) must be in
        // the database before the INSERT ... SELECT reads it.
        entityManager.flush();
        LocalDate from = LocalDate.of(year, month, 1);
        LocalDate to = from.plusMonths(1);

        jdbc.update("DELETE FROM account_period_balances WHERE company_id = ? AND year = ? AND month = ?",
                companyId, year, month);
        int rows = jdbc.update("""
                INSERT INTO account_period_balances
                  (company_id, year, month, account_id, third_party_id, cost_center_id, debit, credit)
                SELECT i.company_id, ?, ?, i.account_id, i.third_party_id, i.cost_center_id,
                       SUM(i.debit), SUM(i.credit)
                FROM journal_entries je
                JOIN journal_entry_items i
                  ON i.company_id = je.company_id AND i.journal_entry_id = je.id
                WHERE je.company_id = ? AND je.is_active = 1
                  AND je.entry_date >= ? AND je.entry_date < ?
                GROUP BY i.company_id, i.account_id, i.third_party_id, i.cost_center_id
                """, year, month, companyId, from, to);
        jdbc.update("UPDATE accounting_periods SET balances_built_at = NOW(6) "
                + "WHERE company_id = ? AND year = ? AND month = ?", companyId, year, month);
        log.info("PERIOD_BALANCES_BUILT | company: {} | period: {}-{} | rows: {}", companyId, year, month, rows);
        return rows;
    }

    /** Drops the month's summary, if any; the month is read live from then on. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void invalidate(Long companyId, LocalDate date) {
        if (companyId == null || date == null) {
            return;
        }
        int marked = jdbc.update("UPDATE accounting_periods SET balances_built_at = NULL "
                        + "WHERE company_id = ? AND year = ? AND month = ? AND balances_built_at IS NOT NULL",
                companyId, date.getYear(), date.getMonthValue());
        if (marked > 0) {
            jdbc.update("DELETE FROM account_period_balances WHERE company_id = ? AND year = ? AND month = ?",
                    companyId, date.getYear(), date.getMonthValue());
            log.info("PERIOD_BALANCES_INVALIDATED | company: {} | period: {}-{}",
                    companyId, date.getYear(), date.getMonthValue());
        }
    }
}
