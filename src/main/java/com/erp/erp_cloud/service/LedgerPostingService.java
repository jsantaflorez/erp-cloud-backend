package com.erp.erp_cloud.service;

import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.entity.DocumentType;
import com.erp.erp_cloud.entity.JournalEntry;
import com.erp.erp_cloud.entity.JournalEntryItem;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.JournalEntryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * C2 (2026-12-04, audit F2-02 / F1-22): the single way journal entries are
 * written. post() for a NEW entry, saveChanges() for an edited one,
 * saveAnnulment() for one just marked annulled; LedgerWriteArchitectureTest
 * fails if any other class saves or deletes through JournalEntryRepository.
 * For a new entry, whoever builds it (a manual entry, an annulment reverse, the
 * year-end closing, the SIEWIN opening, later the invoicing module), this
 * service checks the same rules before saving:
 *  - at least one line, and debits equal credits (BigDecimal compareTo);
 *  - every line's account belongs to the entry's company and is a posting
 *    account;
 *  - the period of the date is open (except for the year-end closing, which
 *    by design posts into a year whose months are already closed);
 * and only THEN takes the document type's consecutive and saves.
 *
 * Taking the consecutive last (F1-22): before, create() took it at the
 * start, so the document type row stayed locked while every line was
 * validated, and everyone creating documents of that type waited in line.
 * Now the lock lives only for the final number + insert.
 */
@Service
public class LedgerPostingService {

    private static final Logger log = LoggerFactory.getLogger(LedgerPostingService.class);

    /** Which period rule applies to the entry date. */
    public enum PeriodRule {
        /** Normal case: the month and the year must be open. */
        MUST_BE_OPEN,
        /** Only the year-end closing process: it posts into the year it is closing. */
        YEAR_END_CLOSING
    }

    private final JournalEntryRepository repository;
    private final DocumentTypeService docTypeService;
    private final AccountingPeriodService periodService;

    // C6: setter-injected so the existing constructors (and unit tests) stay
    // as they are; null in plain unit tests = no monthly summary to drop.
    private AccountPeriodBalanceService periodBalances;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPeriodBalances(AccountPeriodBalanceService periodBalances) {
        this.periodBalances = periodBalances;
    }

    /** C6: any write into a month makes its monthly summary stale. */
    private void invalidateMonth(JournalEntry entry) {
        if (periodBalances != null && entry.getCompany() != null) {
            periodBalances.invalidate(entry.getCompany().getId(), entry.getEntryDate());
        }
    }

    // @Lazy: AccountingPeriodService will itself post its closing entry
    // through this service; the lazy proxy breaks that constructor cycle.
    public LedgerPostingService(JournalEntryRepository repository,
                                DocumentTypeService docTypeService,
                                @Lazy AccountingPeriodService periodService) {
        this.repository = repository;
        this.docTypeService = docTypeService;
        this.periodService = periodService;
    }

    /** Checks the ledger rules, assigns the document number and saves a NEW entry. */
    @Transactional
    public JournalEntry post(JournalEntry entry, PeriodRule periodRule) {
        Long companyId = entry.getCompany().getId();

        if (entry.getItems() == null || entry.getItems().isEmpty()) {
            throw new InvalidOperationException(
                    "Journal entry must contain at least one item.", "LEDGER_ENTRY_WITHOUT_LINES");
        }
        requireBalanced(entry.getItems());
        requirePostingAccountsOfCompany(entry.getItems(), companyId);
        requireCurrencyConsistency(entry.getItems(), functionalCurrencyOf(entry));
        if (periodRule == PeriodRule.MUST_BE_OPEN) {
            periodService.validateDateIsOpen(entry.getEntryDate(), companyId);
        }

        assignDocumentNumber(entry, companyId);
        invalidateMonth(entry);

        JournalEntry saved = repository.save(entry);
        log.info("LEDGER_POSTED | company: {} | number: {} | origin: {} | lines: {}",
                companyId, saved.getDocumentNumber(), saved.getOrigin(), saved.getItems().size());
        return saved;
    }

    /**
     * C2 paso 3: saves an EXISTING entry whose lines were edited, with the same
     * rules as a new one (lines, balance, posting accounts of the company,
     * open period for its date). Flushes so the response carries the new
     * @Version. The document number does not change.
     */
    @Transactional
    public JournalEntry saveChanges(JournalEntry entry) {
        if (entry.getId() == null) {
            throw new IllegalStateException("saveChanges() is for existing entries; use post() for new ones.");
        }
        Long companyId = entry.getCompany().getId();
        if (entry.getItems() == null || entry.getItems().isEmpty()) {
            throw new InvalidOperationException(
                    "Journal entry must contain at least one item.", "LEDGER_ENTRY_WITHOUT_LINES");
        }
        // C4: first, before any query can flush the edited lines.
        requireCurrencyConsistency(entry.getItems(), functionalCurrencyOf(entry));
        requireBalanced(entry.getItems());
        requirePostingAccountsOfCompany(entry.getItems(), companyId);
        periodService.validateDateIsOpen(entry.getEntryDate(), companyId);
        invalidateMonth(entry);

        JournalEntry saved = repository.saveAndFlush(entry);
        log.info("LEDGER_CHANGED | company: {} | number: {}", companyId, saved.getDocumentNumber());
        return saved;
    }

    /**
     * C2 paso 3: saves an entry that its caller has just marked annulled
     * (by reverse, or -- system processes only -- zeroed in place). The
     * caller already decided the annulment is allowed; this only refuses to
     * save an entry that is not actually marked annulled.
     */
    @Transactional
    public JournalEntry saveAnnulment(JournalEntry entry) {
        if (!entry.isAnnulled()) {
            throw new IllegalStateException("saveAnnulment() needs an entry already marked annulled.");
        }
        invalidateMonth(entry);
        JournalEntry saved = repository.save(entry);
        log.info("LEDGER_ANNULLED | company: {} | number: {}",
                entry.getCompany() == null ? null : entry.getCompany().getId(), saved.getDocumentNumber());
        return saved;
    }

    private static String functionalCurrencyOf(JournalEntry entry) {
        String currency = entry.getCompany() == null ? null : entry.getCompany().getFunctionalCurrency();
        return currency == null || currency.isBlank() ? "COP" : currency;
    }

    /**
     * C4 (2026-12-05): every line has a currency of origin. Empty = the
     * functional one (and then no foreign amount or rate). In another
     * currency, amountFx and fxRate are required and debit/credit (always in
     * the functional currency) must be amountFx x fxRate rounded to cents --
     * one cent of tolerance for the module's own rounding.
     */
    public static void requireCurrencyConsistency(List<JournalEntryItem> items, String functionalCurrency) {
        for (int i = 0; i < items.size(); i++) {
            JournalEntryItem item = items.get(i);
            String line = "Line " + (i + 1) + ": ";
            String currency = item.getCurrency() == null || item.getCurrency().isBlank()
                    ? functionalCurrency : item.getCurrency().trim().toUpperCase();
            if (currency.length() != 3 || !isIsoCurrency(currency)) {
                throw new InvalidOperationException(line + "unknown currency " + currency + ".", "INVALID_CURRENCY");
            }
            item.setCurrency(currency);

            if (currency.equals(functionalCurrency)) {
                if (item.getAmountFx() != null || item.getFxRate() != null) {
                    throw new InvalidOperationException(line + "a line in " + functionalCurrency
                            + " has no foreign amount or rate.", "FX_NOT_ALLOWED_IN_FUNCTIONAL_CURRENCY");
                }
                continue;
            }
            BigDecimal fx = item.getAmountFx();
            BigDecimal rate = item.getFxRate();
            if (fx == null || rate == null || fx.signum() <= 0 || rate.signum() <= 0) {
                throw new InvalidOperationException(line + "a line in " + currency
                        + " needs its amount and exchange rate (both greater than zero).", "FX_AMOUNT_AND_RATE_REQUIRED");
            }
            BigDecimal expected = fx.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP);
            BigDecimal debit = item.getDebit() == null ? BigDecimal.ZERO : item.getDebit();
            BigDecimal credit = item.getCredit() == null ? BigDecimal.ZERO : item.getCredit();
            BigDecimal posted = debit.signum() != 0 ? debit : credit;
            if (posted.subtract(expected).abs().compareTo(new BigDecimal("0.01")) > 0) {
                throw new InvalidOperationException(line + currency + " " + fx.toPlainString() + " x "
                        + rate.toPlainString() + " = " + expected.toPlainString() + " " + functionalCurrency
                        + ", but the line has " + posted.toPlainString() + ".", "FX_AMOUNT_MISMATCH");
            }
        }
    }

    private static boolean isIsoCurrency(String code) {
        try {
            java.util.Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * Debits must equal credits exactly. Public so a caller can fail early
     * with the same message before doing more work.
     */
    public static void requireBalanced(List<JournalEntryItem> items) {
        BigDecimal totalDebit = items.stream()
                .map(i -> i.getDebit() != null ? i.getDebit() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalCredit = items.stream()
                .map(i -> i.getCredit() != null ? i.getCredit() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (totalDebit.compareTo(totalCredit) != 0) {
            BigDecimal difference = totalDebit.subtract(totalCredit);
            log.warn("Unbalanced entry attempt: Debit={}, Credit={}, Diff={}", totalDebit, totalCredit, difference);
            throw new InvalidOperationException(String.format(
                    "Journal entry is unbalanced. Debits: %s, Credits: %s, Difference: %s. " +
                            "Please ensure debits equal credits before submitting.",
                    totalDebit.setScale(2, RoundingMode.HALF_UP),
                    totalCredit.setScale(2, RoundingMode.HALF_UP),
                    difference.setScale(2, RoundingMode.HALF_UP)));
        }
    }

    private static void requirePostingAccountsOfCompany(List<JournalEntryItem> items, Long companyId) {
        for (JournalEntryItem item : items) {
            ChartOfAccounts account = item.getAccount();
            if (account == null) {
                throw new InvalidOperationException(
                        "Every journal entry line needs an account.", "LEDGER_LINE_WITHOUT_ACCOUNT");
            }
            if (account.getCompany() == null || !companyId.equals(account.getCompany().getId())) {
                throw new InvalidOperationException(
                        "Account " + account.getCode() + " does not belong to this company.",
                        "LEDGER_ACCOUNT_OTHER_COMPANY");
            }
            if (!account.isPostingAccount()) {
                throw new InvalidOperationException(
                        "Account " + account.getCode() + " is a summary account and cannot receive postings.",
                        "LEDGER_ACCOUNT_NOT_POSTING");
            }
        }
    }

    private void assignDocumentNumber(JournalEntry entry, Long companyId) {
        DocumentType docType = entry.getDocumentType();
        Long next = docTypeService.getNextConsecutive(docType.getId());
        entry.setConsecutive(next);
        entry.setDocumentNumber(documentNumber(docType, next));

        if (repository.existsByCompanyIdAndDocumentNumber(companyId, entry.getDocumentNumber())) {
            log.error("Duplicate document number detected: {}", entry.getDocumentNumber());
            throw new InvalidOperationException(
                    "Document number already exists. This may be a concurrency issue. Please retry.");
        }
    }

    /** PREFIX-number, or just the number when the type has no prefix. */
    public static String documentNumber(DocumentType docType, Long consecutive) {
        return (docType.getPrefix() != null && !docType.getPrefix().isBlank())
                ? docType.getPrefix().trim() + "-" + consecutive
                : consecutive.toString();
    }
}
