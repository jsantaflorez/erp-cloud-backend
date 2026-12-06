package com.erp.erp_cloud.repository;

import com.erp.erp_cloud.dto.TrialBalanceLine;
import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.enums.AccountClass;
import com.erp.erp_cloud.repository.base.TenantAwareRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Repository
public interface ChartOfAccountsRepository extends TenantAwareRepository<ChartOfAccounts, Long> {

    // ═══════════════════════════════════════════════════════════
    // BASIC VALIDATIONS & HIERARCHY (Optimized with Primitive IDs)
    // ═══════════════════════════════════════════════════════════

    /**
     * Basic validations per company
     */
    Optional<ChartOfAccounts> findByCompanyIdAndCode(Long companyId, String code);

    boolean existsByCompanyIdAndCode(Long companyId, String code);

    // NEW (Fase 4, Importar PUC Estandar): lets the import feature refuse
    // to run on a company that already has any account at all -- the
    // button is only offered from an empty Plan de Cuentas (see
    // ChartAccountTemplateImportService).
    boolean existsByCompanyId(Long companyId);

    /**
     * Chart of accounts hierarchy
     */
    // Root accounts (level 1, no parent)
    List<ChartOfAccounts> findByCompanyIdAndParentIsNullOrderByCodeAsc(Long companyId);

    // Direct children of a specific account (Updated to use Long companyId)
    List<ChartOfAccounts> findByCompanyIdAndParentIdOrderByCodeAsc(Long companyId, Long parentId);

    // ADAPTED: Checks if an account has children within the strict scope of the current company ID
    boolean existsByCompanyIdAndParentId(Long companyId, Long parentId);

    // Active accounts filtered by level with pagination (Updated to use Long companyId)
    Page<ChartOfAccounts> findByCompanyIdAndLevelAndActiveTrue(Long companyId, Byte level, Pageable pageable);

    // NEW (2026-09-29): full active chart, every level (not just posting
    // accounts), for the hierarchical "Balance de Prueba" in
    // JournalEntryService.getTrialBalanceDetailed() -- that report needs
    // header/non-posting accounts too, to roll their leaf descendants'
    // balances up into a subtotal per level, which no existing query
    // here returns (they all filter to postingAccount = true, since
    // only posting accounts ever receive journal entry items directly).
    List<ChartOfAccounts> findByCompanyIdAndActiveTrueOrderByCodeAsc(Long companyId);

    // NEW (2026-11-17): todo el plan (activas e inactivas), para el modo
    // "solo agregar cuentas nuevas" del importador de PUC SIEWIN.
    List<ChartOfAccounts> findByCompanyIdOrderByCodeAsc(Long companyId);

    // NEW (2026-10-03): populates the Ganancia/Pérdida account dropdowns on
    // the year-end closing screen. Scoped to EQUITY (class 3) AND
    // postingAccount = true -- explicit user requirement (2026-10-03): the
    // closing entry's balancing line must land on an auxiliary/movement
    // account, never a header, same restriction already enforced
    // everywhere else a posting target is picked.
    List<ChartOfAccounts> findByCompanyIdAndAccountClassAndPostingAccountTrueAndActiveTrueOrderByCodeAsc(
            Long companyId, AccountClass accountClass);

    // ═══════════════════════════════════════════════════════════
    // LEGACY METHODS (Object-based for backward compatibility)
    // ═══════════════════════════════════════════════════════════

    boolean existsByParent(ChartOfAccounts parent);

    // 2026-12-04: an account with active sub-accounts cannot be deactivated.
    boolean existsByParentAndActiveTrue(ChartOfAccounts parent);

    /**
     * Retrieves the complete catalog for a company with pagination.
     * @deprecated Use findAllByCompany(companyId, pageable) from TenantAwareRepository instead.
     */
    @Deprecated
    Page<ChartOfAccounts> findByCompanyId(Long companyId, Pageable pageable);

    // ═══════════════════════════════════════════════════════════
    // ADVANCED FUNCTIONAL QUERIES & REPORTING ENGINE
    // ═══════════════════════════════════════════════════════════

    /**
     * Retrieves accounts enabled for posting (auxiliary accounts)
     * that are active for the current company, with pagination.
     */
    @Query("SELECT c FROM ChartOfAccounts c WHERE c.company.id = :companyId " +
            "AND c.postingAccount = true " +
            "AND c.active = true")
    Page<ChartOfAccounts> findPostingAccounts(@Param("companyId") Long companyId, Pageable pageable);
    // NOTE: findPostingAccounts is a present-tense picklist (e.g. account
    // pickers in the UI) -- unlike the historical reporting queries below,
    // it's correct for it to only offer currently-active accounts, so its
    // "active = true" filter is intentionally left as-is.

    // ═══════════════════════════════════════════════════════════
    // Fase 4 (2026-11-24): selector lookups (top N, ranked in SQL)
    // ═══════════════════════════════════════════════════════════

    /**
     * Ranked search for the account selectors: exact code, code starts
     * with, name starts with, code contains, name contains -- the same
     * ranking the frontend combobox applies, so the top N cut here keeps
     * the best matches. {@code postingOnly} limits it to movement
     * accounts; {@code activeOnly} to active ones (the journal entry form
     * wants both; historical report filters only the first).
     * The patterns arrive already lower-cased and escaped (LookupText).
     */
    @Query("""
        SELECT c FROM ChartOfAccounts c
        WHERE c.company.id = :companyId
          AND (:postingOnly = false OR c.postingAccount = true)
          AND (:activeOnly = false OR c.active = true)
          AND (LOWER(c.code) LIKE :contains ESCAPE '!' OR LOWER(c.name) LIKE :contains ESCAPE '!')
        ORDER BY CASE
            WHEN LOWER(c.code) = :exact THEN 0
            WHEN LOWER(c.code) LIKE :prefix ESCAPE '!' THEN 1
            WHEN LOWER(c.name) LIKE :prefix ESCAPE '!' THEN 2
            WHEN LOWER(c.code) LIKE :contains ESCAPE '!' THEN 3
            ELSE 4 END, c.code
        """)
    List<ChartOfAccounts> lookup(
            @Param("companyId") Long companyId,
            @Param("exact") String exact,
            @Param("prefix") String prefix,
            @Param("contains") String contains,
            @Param("postingOnly") boolean postingOnly,
            @Param("activeOnly") boolean activeOnly,
            Pageable pageable);

    /** Accounts by id, only those of the company (selected values on screen). */
    @Query("SELECT c FROM ChartOfAccounts c WHERE c.company.id = :companyId AND c.id IN :ids ORDER BY c.code")
    List<ChartOfAccounts> findByCompanyAndIdIn(@Param("companyId") Long companyId, @Param("ids") java.util.Collection<Long> ids);

    /**
     * Accounts whose code is a prefix of {@code code} ("5", "51", "5105"
     * for "510510"): the parent candidates of the quick-create modal.
     */
    @Query("SELECT c FROM ChartOfAccounts c WHERE c.company.id = :companyId " +
            "AND :code LIKE CONCAT(c.code, '%') ORDER BY c.code")
    List<ChartOfAccounts> findCodePrefixesOf(@Param("companyId") Long companyId, @Param("code") String code);

    /** 2026-12-06 (Balance General diagnostics): posting accounts with these codes. */
    @Query("SELECT c FROM ChartOfAccounts c WHERE c.company.id = :companyId AND c.postingAccount = true AND c.code IN :codes")
    List<ChartOfAccounts> findPostingByCodes(@Param("companyId") Long companyId,
                                             @Param("codes") java.util.Collection<String> codes);

    /**
     * Functional searches for UI using custom JPQL to ensure multi-tenant security.
     */
    @Query("SELECT c FROM ChartOfAccounts c WHERE c.company.id = :companyId AND " +
            "(LOWER(c.name) LIKE LOWER(CONCAT('%', :text, '%')) OR " +
            "c.code LIKE CONCAT(:text, '%'))")
    Page<ChartOfAccounts> searchByText(
            @Param("companyId") Long companyId,
            @Param("text") String text,
            Pageable pageable);

    @Query("""
        SELECT new com.erp.erp_cloud.dto.TrialBalanceLine(
            a.code, 
            a.name, 
            COALESCE(SUM(i.debit), 0), 
            COALESCE(SUM(i.credit), 0)
        )
        FROM JournalEntryItem i
        JOIN i.account a
        WHERE a.company.id = :companyId
        GROUP BY a.code, a.name
        ORDER BY a.code ASC
    """)
    List<TrialBalanceLine> getTrialBalance(@Param("companyId") Long companyId);

    /**
     * Checks if an account has any journal entry items under the current company context.
     * Used to prevent deletion/deactivation of accounts with movements.
     */
    @Query("SELECT CASE WHEN COUNT(item) > 0 THEN true ELSE false END " +
            "FROM JournalEntryItem item " +
            "WHERE item.account = :account " +
            "AND item.account.company.id = :companyId")
    boolean existsByCompanyIdAndAccount(@Param("companyId") Long companyId, @Param("account") ChartOfAccounts account);

    /**
     * Legacy integrity check.
     */
    @Query("SELECT CASE WHEN COUNT(item) > 0 THEN true ELSE false END " +
            "FROM JournalEntryItem item " +
            "WHERE item.account = :account")
    boolean existsByAccount(@Param("account") ChartOfAccounts account);

    /**
     * Gets all accounts for a specific account class for balance sheet generation.
     */
    @Query("""
        SELECT 
            a.code,
            a.name,
            a.accountCategory,
            a.displayOrder
        FROM ChartOfAccounts a
        WHERE a.company.id = :companyId
          AND a.accountClass = :accountClass
          AND a.financialStatement = 'BALANCE_SHEET'
          AND a.postingAccount = true
        ORDER BY a.displayOrder, a.code
    """)
    List<Object[]> getAccountsForBalanceSheet(
            @Param("companyId") Long companyId,
            @Param("accountClass") AccountClass accountClass
    );
    // (query above intentionally dropped "AND a.active = true" -- see the
    // BUG FIX note on getAccountBalancesAsOfDate in JournalEntryRepository
    // for why. FinancialStatementService.buildSectionsForClass() already
    // discards any account whose balance comes back zero, so this can't
    // bring back deactivated accounts that never had real activity --
    // only ones with a genuine historical balance.)

    /**
     * Generates Trial Balance as of a specific date.
     */
    @Query("""
        SELECT new com.erp.erp_cloud.dto.TrialBalanceLine(
            a.code, 
            a.name, 
            COALESCE(SUM(i.debit), 0), 
            COALESCE(SUM(i.credit), 0)
        )
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND je.entryDate >= :liveFrom
          AND je.entryDate <= :asOfDate
          AND a.postingAccount = true
        GROUP BY a.code, a.name
        ORDER BY a.code ASC
    """)
    List<TrialBalanceLine> getTrialBalance(
            @Param("companyId") Long companyId,
            @Param("liveFrom") LocalDate liveFrom,
            @Param("asOfDate") LocalDate asOfDate
    );

    /**
     * Gets opening balances as of a specific date.
     */
    @Query("""
        SELECT 
            a.code,
            CASE 
                WHEN a.nature = 'D' THEN COALESCE(SUM(i.debit), 0) - COALESCE(SUM(i.credit), 0)
                ELSE COALESCE(SUM(i.credit), 0) - COALESCE(SUM(i.debit), 0)
            END as openingBalance
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND je.entryDate >= :liveFrom
          AND je.entryDate < :startDate
          AND a.postingAccount = true
          AND a.closesAtYearEnd = false
        GROUP BY a.code, a.nature
    """)
    List<Object[]> getOpeningBalances(
            @Param("companyId") Long companyId,
            @Param("liveFrom") LocalDate liveFrom,
            @Param("startDate") LocalDate startDate
    );

    /**
     * Gets opening balances for a range of accounts as of a specific date. (For Auxiliary)
     */
    @Query("""
        SELECT 
            a.code,
            CASE 
                WHEN a.nature = 'D' THEN COALESCE(SUM(i.debit), 0) - COALESCE(SUM(i.credit), 0)
                ELSE COALESCE(SUM(i.credit), 0) - COALESCE(SUM(i.debit), 0)
            END as openingBalance
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND je.entryDate >= :liveFrom
          AND je.entryDate < :startDate
          AND a.code BETWEEN :startAccount AND :endAccount
          AND a.postingAccount = true
        GROUP BY a.code, a.nature
        ORDER BY a.code ASC
    """)
    List<Object[]> getOpeningBalancesForAuxiliary(
            @Param("companyId") Long companyId,
            @Param("liveFrom") LocalDate liveFrom,
            @Param("startDate") LocalDate startDate,
            @Param("startAccount") String startAccount,
            @Param("endAccount") String endAccount
    );

    /**
     * Gets period activity (debits and credits) within a date range.
     */
    @Query("""
        SELECT 
            a.code,
            a.name,
            a.accountClass,
            a.closesAtYearEnd,
            COALESCE(SUM(i.debit), 0),
            COALESCE(SUM(i.credit), 0)
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND je.entryDate >= :startDate
          AND je.entryDate <= :endDate
          AND a.postingAccount = true
        GROUP BY a.code, a.name, a.accountClass, a.closesAtYearEnd
        ORDER BY a.code
    """)
    List<Object[]> getPeriodActivity(
            @Param("companyId") Long companyId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    /**
     * Same as {@link #getPeriodActivity} (debits/credits per posting
     * account within a date range), EXCLUDING postings made through the
     * auto-generated "CIERRE" (year-end closing) DocumentType.
     *
     * BUG FIX (2026-10-12): the hierarchical Estado de Resultados
     * (getIncomeStatementDetailed()) used getPeriodActivity() directly,
     * same as the Trial Balance Detallado -- correct for the Trial
     * Balance, since it legitimately needs the closing entry's effect
     * to show the real (zeroed) closing balance of each result account.
     * But for a full fiscal year range, the closing entry is dated
     * December 31 of that same year (AccountingPeriodService.
     * buildClosingEntry(), entry.setEntryDate(LocalDate.of(year, 12,
     * 31))) -- squarely inside the report's own date range. Its lines
     * debit every Ingresos account for its full credit balance and
     * credit every Gastos/Costos account for its full debit balance,
     * so summing it together with the year's real activity nets every
     * result account to (near) zero. That made the Estado de
     * Resultados come back empty for any CLOSED year, while an open
     * year (no closing entry yet) looked fine -- reported by the user:
     * "el reporte debe poder consultarse para cualquier año [...],
     * aunque las cuentas ya se hayan trasladado al patrimonio", same
     * as their legacy SIEWIN system. The Estado de Resultados is a
     * report of the period's own economic activity, not of post-closing
     * balances, so it has to exclude the closing entry's own lines
     * regardless of whether the year is open or closed -- fixing this
     * by filtering it out here, as its own dedicated query, keeps
     * getPeriodActivity() itself (and the Trial Balance Detallado that
     * depends on it) completely unchanged.
     *
     * C1 (2026-12-03, F1-08): matched by systemKind = CLOSING, no longer by
     * the code "CIERRE" (a user type could have had that code).
     * CLOSING_DOC_TYPE_CODE ("CIERRE") is a fixed, well-known code --
     * DocumentTypeService.findOrCreateClosingDocumentType() always
     * creates exactly one DocumentType with this code per company, and
     * every closing entry is posted through it (never reused for
     * anything else), so matching on the code is safe and requires no
     * join on company for the DocumentType itself (je already carries
     * the tenant's own document type).
     */
    @Query("""
        SELECT 
            a.code,
            a.name,
            a.accountClass,
            a.closesAtYearEnd,
            COALESCE(SUM(i.debit), 0),
            COALESCE(SUM(i.credit), 0)
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND je.entryDate >= :startDate
          AND je.entryDate <= :endDate
          AND a.postingAccount = true
          AND (je.documentType.systemKind IS NULL
               OR je.documentType.systemKind <> com.erp.erp_cloud.enums.DocumentTypeSystemKind.CLOSING)
        GROUP BY a.code, a.name, a.accountClass, a.closesAtYearEnd
        ORDER BY a.code
    """)
    List<Object[]> getPeriodActivityExcludingClosingEntries(
            @Param("companyId") Long companyId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    /**
     * Gets all accounts for a specific account class for Income Statement generation.
     *
     * BUG FIX (2026-10-10): periodBalance used to flip sign per the
     * account's OWN nature (D/C), same bug as the Balance Sheet's
     * getAccountBalances() -- see FinancialStatementService for the full
     * story. That broke the moment a class mixed accounts of opposite
     * nature, e.g. a contra-revenue account ("Devoluciones en Ventas",
     * nature D, under the credit-normal REVENUE class) or a contra-cost
     * account ("Descuentos en Compras", nature C, under the debit-normal
     * COST/EXPENSE classes) would come back positive and get ADDED
     * instead of subtracted. Fixed: this query now always returns the
     * RAW, nature-agnostic balance (debit - credit); the sign is
     * oriented once per section's normal polarity in
     * FinancialStatementService.buildSectionsForIncomeStatement(), not
     * per individual account.
     */
    @Query("""
        SELECT 
            a.code,
            a.name,
            a.accountCategory,
            a.displayOrder,
            COALESCE(SUM(i.debit), 0) - COALESCE(SUM(i.credit), 0) as periodBalance
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND a.accountClass = :accountClass
          AND a.financialStatement = 'INCOME_STATEMENT'
          AND a.closesAtYearEnd = true
          AND a.postingAccount = true
          AND je.entryDate >= :startDate
          AND je.entryDate <= :endDate
        GROUP BY a.code, a.name, a.accountCategory, a.displayOrder
        HAVING COALESCE(SUM(i.debit), 0) - COALESCE(SUM(i.credit), 0) <> 0
        ORDER BY a.displayOrder, a.code
    """)
    List<Object[]> getAccountsForIncomeStatement(
            @Param("companyId") Long companyId,
            @Param("accountClass") AccountClass accountClass,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    /**
     * Alternative simplified query if the above HAVING clause causes issues.
     *
     * BUG FIX (2026-10-10): same nature-agnostic fix as
     * getAccountsForIncomeStatement() above -- kept consistent even
     * though this variant is currently unused, so it isn't a landmine
     * if it's ever wired in later.
     */
    @Query("""
        SELECT 
            a.code,
            a.name,
            a.accountCategory,
            a.displayOrder,
            COALESCE(SUM(i.debit), 0) - COALESCE(SUM(i.credit), 0) as periodBalance
        FROM JournalEntryItem i
        JOIN i.account a
        JOIN i.journalEntry je
        WHERE a.company.id = :companyId
          AND a.accountClass = :accountClass
          AND a.financialStatement = 'INCOME_STATEMENT'
          AND a.closesAtYearEnd = true
          AND a.postingAccount = true
          AND je.entryDate >= :startDate
          AND je.entryDate <= :endDate
        GROUP BY a.code, a.name, a.accountCategory, a.displayOrder
        ORDER BY a.displayOrder, a.code
    """)
    List<Object[]> getAccountsForIncomeStatementSimple(
            @Param("companyId") Long companyId,
            @Param("accountClass") AccountClass accountClass,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );
}