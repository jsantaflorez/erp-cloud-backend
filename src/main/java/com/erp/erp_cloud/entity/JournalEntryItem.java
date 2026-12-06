package com.erp.erp_cloud.entity;

import com.erp.erp_cloud.exception.InvalidOperationException;
import jakarta.persistence.*;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

import java.io.Serializable;
import java.math.BigDecimal;

@Entity
@Table(name = "journal_entry_items")
@Getter
@Setter
@EqualsAndHashCode(callSuper = true)
public class JournalEntryItem extends BaseEntity implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "journal_entry_id", nullable = false)
    private JournalEntry journalEntry;

    /**
     * Tenant of this line, always copied from its journal entry (audit
     * 2026-11-02, M5). It exists so the database can enforce, through
     * composite foreign keys (company_id, account_id) etc., that a line never
     * references another company's account, third party, cost center or tax.
     * See sql/2026-11-02_tenant_integrity_and_indexes.sql. Never set by hand.
     */
    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false)
    private ChartOfAccounts account;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "third_party_id")
    private ThirdParty thirdParty;

    /**
     * Stores the specific Cost Center or Sub-center.
     * Business logic will ensure this center has allowsMovement = true.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cost_center_id")
    private CostCenter costCenter;

    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal debit = BigDecimal.ZERO;

    @Column(nullable = false, precision = 18, scale = 2)
    private BigDecimal credit = BigDecimal.ZERO;

    // NEW (2026-10-14, user request): when this line's account is
    // parameterized with a Tax (taxes.account_id, see Tax.java), the
    // debit/credit above are computed server-side from this base --
    // see JournalEntryService.handleTax(). Both nullable: most lines
    // are not tax-parameterized at all. Storing the actual Tax used
    // (not re-deriving it from the account at report time) keeps the
    // link historically accurate even if the account's tax mapping or
    // the Tax catalog itself changes later -- the Informe de IVA and
    // Informe/Certificado de Retenciones read these two fields
    // directly instead of reverse-engineering the base from the
    // amount, which would silently break if an account were ever
    // reused for more than one rate.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tax_id")
    private Tax tax;

    @Column(name = "tax_base", precision = 18, scale = 2)
    private BigDecimal taxBase;

    // C5 (2026-12-05, V21): the rate APPLIED to this line (the tax's rate on
    // the entry date). A later rate change never alters what was posted.
    @Column(name = "tax_rate", precision = 10, scale = 4)
    private BigDecimal taxRate;

    // C4 (2026-12-05, V20): currency the line was originated in. debit/credit
    // are ALWAYS in the company's functional currency; for a foreign-currency
    // line, amountFx is the amount in that currency and fxRate the functional
    // units per unit, with debit/credit = amountFx x fxRate (checked by
    // LedgerPostingService). In the functional currency both stay null.
    @Column(name = "currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String currency = "COP";

    @Column(name = "amount_fx", precision = 20, scale = 4)
    private BigDecimal amountFx;

    @Column(name = "fx_rate", precision = 20, scale = 10)
    private BigDecimal fxRate;

    /**
     * Validates the item before persisting to the database.
     *
     * Package-private (not private) so a plain unit test can call it
     * directly -- this only ever ran via a real JPA lifecycle callback, so
     * it had zero test coverage before the bug below was found.
     */
    @PrePersist
    @PreUpdate
    void validateAmounts() {
        // M5 (audit 2026-11-02): keep the denormalized tenant in sync with the
        // header. Done here because JPA allows a single @PrePersist/@PreUpdate
        // callback method per entity class.
        if (journalEntry != null && journalEntry.getCompany() != null) {
            companyId = journalEntry.getCompany().getId();
        }

        // BUG FIX: JournalEntryService.annul() deliberately zeroes out
        // every item's debit AND credit to neutralize the entry's
        // financial effect (see annul()) -- that's the one legitimate case
        // where neither amount is set. Without this exception, annul()
        // could never actually succeed: this callback rejected the exact
        // zeroed items it produces, on every single annulment, with a raw
        // English "must have either a debit or a credit" message.
        if (journalEntry != null && journalEntry.isAnnulled()) {
            return;
        }

        boolean hasDebit = debit.compareTo(BigDecimal.ZERO) > 0;
        boolean hasCredit = credit.compareTo(BigDecimal.ZERO) > 0;

        if (hasDebit && hasCredit) {
            throw new InvalidOperationException(
                    "An item cannot have both a debit and a credit.", "ITEM_HAS_BOTH_DEBIT_AND_CREDIT");
        }
        if (!hasDebit && !hasCredit) {
            throw new InvalidOperationException(
                    "An item must have either a debit or a credit.", "ITEM_MISSING_DEBIT_OR_CREDIT");
        }
    }

    @Column(length = 255)
    private String description;
}