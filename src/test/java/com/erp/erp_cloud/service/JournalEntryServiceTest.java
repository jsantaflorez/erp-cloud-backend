package com.erp.erp_cloud.service;

import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.dto.JournalEntryResponseDTO;
import com.erp.erp_cloud.entity.*;
import com.erp.erp_cloud.enums.AccountClass;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.CostCenterRepository;
import com.erp.erp_cloud.repository.JournalEntryRepository;
import com.erp.erp_cloud.repository.ThirdPartyRepository;
import com.erp.erp_cloud.repository.TaxRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.security.UserPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Plain unit tests for JournalEntryService -- no Spring context, no
 * database. This is the core of the double-entry accounting engine, so
 * coverage focuses on the highest-risk business rules: balance (debit ==
 * credit, zero tolerance), the date/period gate, one-sided line items,
 * account eligibility (active + posting-only), and the third
 * party/cost-center requirements driven by the account's own flags.
 * No manual QA checklist section exists for this module (it postdates
 * checklist-pruebas-erp.md), so this is derived straight from the code.
 *
 * Runs via `./gradlew test` (no live MySQL needed).
 */
class JournalEntryServiceTest {

    private static final Long COMPANY_ID = 1L;
    private static final Long DOC_TYPE_ID = 10L;
    private static final Long DEBIT_ACCOUNT_ID = 100L;
    private static final Long CREDIT_ACCOUNT_ID = 200L;
    private static final Long THIRD_PARTY_ID = 300L;
    private static final Long COST_CENTER_ID = 400L;

    @Mock private JournalEntryRepository repository;
    @Mock private ChartOfAccountsRepository accountRepository;
    @Mock private ThirdPartyRepository thirdPartyRepository;
    @Mock private CostCenterRepository costCenterRepository;
    @Mock private DocumentTypeService docTypeService;
    @Mock private AccountingPeriodService accountingPeriodService;
    @Mock private CompanyRepository companyRepository;
    @Mock private TaxRepository taxRepository;
    @Mock private JournalEntryHistoryService historyService;
    @Mock private com.erp.erp_cloud.audit.AuditLogService audit;

    private JournalEntryService service;
    private Company testCompany;
    private DocumentType testDocType;
    private ChartOfAccounts debitAccount;
    private ChartOfAccounts creditAccount;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        TenantContext.setCurrentTenant(COMPANY_ID);

        service = new JournalEntryService(repository, accountRepository, thirdPartyRepository,
                costCenterRepository, docTypeService, accountingPeriodService, companyRepository, taxRepository,
                historyService,
                // C2: the real ledger over the same mocks, so these tests keep
                // covering numbering, balance and period through it.
                new LedgerPostingService(repository, docTypeService, accountingPeriodService), audit);

        testCompany = new Company();
        testCompany.setId(COMPANY_ID);
        when(companyRepository.getReferenceById(COMPANY_ID)).thenReturn(testCompany);

        testDocType = new DocumentType();
        testDocType.setId(DOC_TYPE_ID);
        testDocType.setCode("FV");
        testDocType.setPrefix("FV");
        testDocType.setCompany(testCompany);

        debitAccount = plainAccount(DEBIT_ACCOUNT_ID, "110505");
        creditAccount = plainAccount(CREDIT_ACCOUNT_ID, "220505");

        when(docTypeService.findById(DOC_TYPE_ID)).thenReturn(testDocType);
        when(docTypeService.getNextConsecutive(DOC_TYPE_ID)).thenReturn(1L);
        when(accountRepository.findById(DEBIT_ACCOUNT_ID)).thenReturn(Optional.of(debitAccount));
        when(accountRepository.findById(CREDIT_ACCOUNT_ID)).thenReturn(Optional.of(creditAccount));
        when(repository.save(any(JournalEntry.class))).thenAnswer(invocation -> {
            JournalEntry e = invocation.getArgument(0);
            if (e.getId() == null) e.setId(500L);
            return e;
        });
        // update() flushes (Bloque A) so the response carries the new @Version.
        when(repository.saveAndFlush(any(JournalEntry.class))).thenAnswer(invocation -> invocation.getArgument(0));
        // accountingPeriodService.validateDateIsOpen(...) is void -- Mockito's
        // default is a no-op, i.e. "period is open", unless a test stubs it
        // with doThrow(...) to simulate a closed period.
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    // ============================================================
    // Fixtures
    // ============================================================

    private ChartOfAccounts plainAccount(Long id, String code) {
        ChartOfAccounts a = new ChartOfAccounts();
        a.setId(id);
        a.setCode(code);
        a.setName("Account " + code);
        a.setCompany(testCompany);
        a.setActive(true);
        a.setPostingAccount(true);
        a.setRequiresThirdParty(false);
        a.setRequiresCostCenter(false);
        return a;
    }

    // Builds a ChartOfAccounts fixture for the hierarchical
    // getTrialBalanceDetailed() tests below -- unlike plainAccount()
    // above (used for journal-entry-posting tests, where only the leaf
    // account itself matters), these need accountClass (switched on by
    // getAccountClassDisplay(), NPEs on null), level and parent wired up
    // to actually exercise the rollup.
    private ChartOfAccounts hierarchyAccount(String code, String name, int level, ChartOfAccounts parent,
                                              AccountClass accountClass, boolean postingAccount) {
        ChartOfAccounts a = new ChartOfAccounts();
        a.setCode(code);
        a.setName(name);
        a.setCompany(testCompany);
        a.setActive(true);
        a.setLevel((byte) level);
        a.setParent(parent);
        a.setAccountClass(accountClass);
        a.setPostingAccount(postingAccount);
        a.setClosesAtYearEnd(false);
        return a;
    }

    private JournalEntryRequest.ItemRequest item(Long accountId, BigDecimal debit, BigDecimal credit) {
        JournalEntryRequest.ItemRequest i = new JournalEntryRequest.ItemRequest();
        i.setAccountId(accountId);
        i.setDebit(debit);
        i.setCredit(credit);
        return i;
    }

    private JournalEntryRequest balancedRequest(LocalDate date) {
        JournalEntryRequest req = new JournalEntryRequest();
        req.setEntryDate(date);
        req.setDocumentTypeId(DOC_TYPE_ID);
        req.setDescription("Test entry");
        req.setItems(new ArrayList<>(List.of(
                item(DEBIT_ACCOUNT_ID, new BigDecimal("100.00"), BigDecimal.ZERO),
                item(CREDIT_ACCOUNT_ID, BigDecimal.ZERO, new BigDecimal("100.00"))
        )));
        return req;
    }

    private JournalEntry existingEntry(LocalDate date) {
        JournalEntry entry = new JournalEntry();
        entry.setId(999L);
        entry.setCompany(testCompany);
        entry.setDocumentType(testDocType);
        entry.setEntryDate(date);
        entry.setDescription("Original description");
        entry.setDocumentNumber("FV-1");
        entry.setConsecutive(1L);
        entry.setActive(true);
        entry.setAnnulled(false);

        JournalEntryItem debitItem = new JournalEntryItem();
        debitItem.setAccount(debitAccount);
        debitItem.setDebit(new BigDecimal("100.00"));
        debitItem.setCredit(BigDecimal.ZERO);
        entry.addItem(debitItem);

        JournalEntryItem creditItem = new JournalEntryItem();
        creditItem.setAccount(creditAccount);
        creditItem.setDebit(BigDecimal.ZERO);
        creditItem.setCredit(new BigDecimal("100.00"));
        entry.addItem(creditItem);

        return entry;
    }

    // ============================================================
    // create() -- date & period gate
    // ============================================================

    @Test
    @DisplayName("create() persists a balanced entry and generates PREFIX-consecutive as the document number")
    void create_success_basicBalancedEntry() {
        JournalEntryResponseDTO result = service.create(balancedRequest(LocalDate.now()));

        assertThat(result.getDocumentNumber()).isEqualTo("FV-1");
        assertThat(result.getItems()).hasSize(2);
        // C2: checked early by create() (fails fast, before the lines) and
        // again by the ledger right before saving -- same transaction.
        verify(accountingPeriodService, org.mockito.Mockito.times(2))
                .validateDateIsOpen(any(LocalDate.class), org.mockito.ArgumentMatchers.eq(COMPANY_ID));
    }

    @Test
    @DisplayName("create() always binds the entry header to the current tenant's company")
    void create_bindsCompany_regressionGuardForNullCompanyIdBug() {
        // REGRESSION GUARD: createEntryHeader() once left entry.setCompany(...)
        // as a comment only, so every save hit the DB's NOT NULL constraint on
        // company_id -- surfacing as a "required field missing" error with no
        // field visibly missing on the form. Same class of bug fixed earlier
        // this session in TaxService/ThirdPartyService.
        service.create(balancedRequest(LocalDate.now()));

        ArgumentCaptor<JournalEntry> captor = ArgumentCaptor.forClass(JournalEntry.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getCompany()).isEqualTo(testCompany);
        assertThat(captor.getValue().getCompany().getId()).isEqualTo(COMPANY_ID);
    }

    @Test
    @DisplayName("create() response exposes the real accountId/thirdPartyId/costCenterId/documentTypeId, not just display strings (REGRESSION GUARD)")
    void create_response_exposesRealIdsForEditing() {
        // BUG FIX GUARD: the response DTO used to carry only display
        // strings (accountCode/accountName, thirdPartyIdNumber/Name,
        // costCenterName) -- enough to *show* an entry but not enough for
        // a frontend edit form to know which option to pre-select in each
        // picker. Also covers documentTypeId at the header level.
        debitAccount.setRequiresThirdParty(true);
        debitAccount.setRequiresCostCenter(true);

        ThirdParty tp = new ThirdParty();
        tp.setId(THIRD_PARTY_ID);
        tp.setCompany(testCompany);
        tp.setActive(true);
        tp.setDocumentNumber("900373115");
        when(thirdPartyRepository.findById(THIRD_PARTY_ID)).thenReturn(Optional.of(tp));

        CostCenter cc = new CostCenter();
        cc.setId(COST_CENTER_ID);
        cc.setCompany(testCompany);
        cc.setActive(true);
        cc.setAllowsMovement(true);
        when(costCenterRepository.findById(COST_CENTER_ID)).thenReturn(Optional.of(cc));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setThirdPartyId(THIRD_PARTY_ID);
        request.getItems().get(0).setCostCenterId(COST_CENTER_ID);

        JournalEntryResponseDTO result = service.create(request);

        assertThat(result.getDocumentTypeId()).isEqualTo(DOC_TYPE_ID);
        assertThat(result.getItems().get(0).getAccountId()).isEqualTo(DEBIT_ACCOUNT_ID);
        assertThat(result.getItems().get(0).getThirdPartyId()).isEqualTo(THIRD_PARTY_ID);
        assertThat(result.getItems().get(0).getCostCenterId()).isEqualTo(COST_CENTER_ID);
        assertThat(result.getItems().get(1).getAccountId()).isEqualTo(CREDIT_ACCOUNT_ID);
    }

    @Test
    @DisplayName("create() rejects a null entry date")
    void create_nullEntryDate_throws() {
        assertThatThrownBy(() -> service.create(balancedRequest(null)))
                .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    @DisplayName("create() rejects a future entry date")
    void create_futureEntryDate_throws() {
        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now().plusDays(1))))
                .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    @DisplayName("create() allows an entry date far in the past -- catching up a prior fiscal year is normal, not an edge case")
    void create_veryOldEntryDate_succeeds() {
        // No fixed "how far back" cutoff: e.g. posting into 2025 while 2026
        // is already active must work. AccountingPeriodService's explicit
        // period lock -- not a day-count -- is what governs this; see
        // create_periodClosed_propagates below for that boundary.
        JournalEntryResponseDTO result = service.create(balancedRequest(LocalDate.now().minusYears(1)));

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("create() propagates a closed-period rejection from AccountingPeriodService")
    void create_periodClosed_propagates() {
        doThrow(new InvalidOperationException("The period is CLOSED."))
                .when(accountingPeriodService).validateDateIsOpen(any(LocalDate.class), any(Long.class));

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("CLOSED");
    }

    // ============================================================
    // create() -- items & balance
    // ============================================================

    @Test
    @DisplayName("create() rejects an entry with no items")
    void create_noItems_throws() {
        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.setItems(new ArrayList<>());

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    @DisplayName("create() rejects an unbalanced entry (debits != credits, zero tolerance)")
    void create_unbalancedEntry_throws() {
        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(1).setCredit(new BigDecimal("99.99")); // off by a cent

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("unbalanced");
    }

    @Test
    @DisplayName("create() rejects a line item carrying both a debit and a credit")
    void create_itemWithBothDebitAndCredit_throws() {
        JournalEntryRequest request = balancedRequest(LocalDate.now());
        // Keep the GLOBAL total balanced (debit sum == credit sum) so the
        // per-item structural check -- not the balance check -- is what
        // rejects this request. Item #1 (index 0) is invalid on its own:
        // it carries both a debit and a credit.
        request.getItems().get(0).setDebit(new BigDecimal("50.00"));
        request.getItems().get(0).setCredit(new BigDecimal("50.00"));
        request.getItems().get(1).setDebit(new BigDecimal("50.00"));
        request.getItems().get(1).setCredit(new BigDecimal("50.00"));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("cannot have both");
    }

    @Test
    @DisplayName("create() rejects a line item with neither a debit nor a credit")
    void create_itemWithNeitherDebitNorCredit_throws() {
        JournalEntryRequest request = balancedRequest(LocalDate.now());
        // The first two items stay valid and balanced (100 debit / 100
        // credit); a harmless third 0/0 item is appended so the GLOBAL
        // balance check still passes and the per-item loop is what
        // rejects it, once it reaches this item.
        request.getItems().add(item(DEBIT_ACCOUNT_ID, BigDecimal.ZERO, BigDecimal.ZERO));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("must have either debit or credit");
    }

    @Test
    @DisplayName("create() scales amounts to 2 decimals with HALF_UP rounding")
    void create_scalesAmounts_toTwoDecimalsHalfUp() {
        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setDebit(new BigDecimal("100.005")); // rounds to 100.01
        request.getItems().get(1).setCredit(new BigDecimal("100.005"));

        JournalEntryResponseDTO result = service.create(request);

        assertThat(result.getItems().get(0).getDebit()).isEqualByComparingTo("100.01");
    }

    // ============================================================
    // create() -- document type & document number
    // ============================================================

    @Test
    @DisplayName("create() rejects a document type that belongs to a different company")
    void create_documentTypeFromDifferentCompany_throws() {
        Company otherCompany = new Company();
        otherCompany.setId(999L);
        testDocType.setCompany(otherCompany);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    @DisplayName("create() rejects CIERRE as a manually-chosen document type (REGRESSION GUARD)")
    void create_closingDocType_throws() {
        testDocType.setCode("CIERRE");
        testDocType.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.CLOSING);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("reserved");
                    assertThat(ex.getErrorCode()).isEqualTo("CLOSING_DOC_TYPE_RESERVED");
                });
    }

    @Test
    @DisplayName("create() rejects APERTURA as a manually-chosen document type (REGRESSION GUARD)")
    void create_openingDocType_throws() {
        // NEW (2026-11-12): mirrors create_closingDocType_throws() above --
        // APERTURA is auto-generated by SiewinBalanceImportService and must
        // never be selectable for a manual entry. See
        // claude/analisis-migracion-saldos-siewin-2026-11-12.md, section 2.3.
        testDocType.setCode("APERTURA");
        testDocType.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.OPENING);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("reserved");
                    assertThat(ex.getErrorCode()).isEqualTo("OPENING_DOC_TYPE_RESERVED");
                });
    }

    @Test
    @DisplayName("create() rejects a duplicate document number as a concurrency guard")
    void create_duplicateDocumentNumber_throws() {
        when(repository.existsByCompanyIdAndDocumentNumber(COMPANY_ID, "FV-1")).thenReturn(true);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    @DisplayName("create() generates a bare consecutive as the document number when the document type has no prefix")
    void create_documentNumber_withoutPrefix() {
        testDocType.setPrefix(null);

        JournalEntryResponseDTO result = service.create(balancedRequest(LocalDate.now()));

        assertThat(result.getDocumentNumber()).isEqualTo("1");
    }

    // ============================================================
    // create() -- account eligibility
    // ============================================================

    @Test
    @DisplayName("create() rejects a non-existent account")
    void create_accountNotFound_throwsResourceNotFound() {
        when(accountRepository.findById(DEBIT_ACCOUNT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("create() rejects an inactive account")
    void create_accountInactive_throws() {
        debitAccount.setActive(false);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    @DisplayName("create() rejects a non-posting (summary) account")
    void create_accountNotPosting_throws() {
        debitAccount.setPostingAccount(false);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("not a posting account");
    }

    // ============================================================
    // create() -- third party requirement
    // ============================================================

    @Test
    @DisplayName("create() requires a third party when the account demands one")
    void create_accountRequiresThirdParty_missingId_throws() {
        debitAccount.setRequiresThirdParty(true);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("requires a Third Party");
    }

    @Test
    @DisplayName("create() binds a valid, active third party when the account requires one")
    void create_accountRequiresThirdParty_valid_setsThirdParty() {
        debitAccount.setRequiresThirdParty(true);
        ThirdParty tp = new ThirdParty();
        tp.setId(THIRD_PARTY_ID);
        tp.setCompany(testCompany);
        tp.setActive(true);
        tp.setDocumentNumber("900373115");
        when(thirdPartyRepository.findById(THIRD_PARTY_ID)).thenReturn(Optional.of(tp));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setThirdPartyId(THIRD_PARTY_ID);

        JournalEntryResponseDTO result = service.create(request);

        assertThat(result.getItems().get(0).getThirdPartyIdNumber()).isEqualTo("900373115");
    }

    @Test
    @DisplayName("create() rejects an inactive third party")
    void create_accountRequiresThirdParty_inactiveThirdParty_throws() {
        debitAccount.setRequiresThirdParty(true);
        ThirdParty tp = new ThirdParty();
        tp.setId(THIRD_PARTY_ID);
        tp.setCompany(testCompany);
        tp.setActive(false);
        when(thirdPartyRepository.findById(THIRD_PARTY_ID)).thenReturn(Optional.of(tp));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setThirdPartyId(THIRD_PARTY_ID);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("inactive");
    }

    // ============================================================
    // create() -- cost center requirement
    // ============================================================

    @Test
    @DisplayName("create() requires a cost center when the account demands one")
    void create_accountRequiresCostCenter_missingId_throws() {
        debitAccount.setRequiresCostCenter(true);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("requires a Cost Center");
    }

    @Test
    @DisplayName("create() binds a valid, active cost center when the account requires one")
    void create_accountRequiresCostCenter_valid_setsCostCenter() {
        debitAccount.setRequiresCostCenter(true);
        CostCenter cc = new CostCenter();
        cc.setId(COST_CENTER_ID);
        cc.setCompany(testCompany);
        cc.setActive(true);
        cc.setName("Administration");
        when(costCenterRepository.findById(COST_CENTER_ID)).thenReturn(Optional.of(cc));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setCostCenterId(COST_CENTER_ID);

        JournalEntryResponseDTO result = service.create(request);

        assertThat(result.getItems().get(0).getCostCenterName()).isEqualTo("Administration");
    }

    @Test
    @DisplayName("create() rejects an inactive cost center")
    void create_accountRequiresCostCenter_inactiveCostCenter_throws() {
        debitAccount.setRequiresCostCenter(true);
        CostCenter cc = new CostCenter();
        cc.setId(COST_CENTER_ID);
        cc.setCompany(testCompany);
        cc.setActive(false);
        when(costCenterRepository.findById(COST_CENTER_ID)).thenReturn(Optional.of(cc));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(0).setCostCenterId(COST_CENTER_ID);

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("inactive");
    }

    // ============================================================
    // create() -- tax-linked accounts (2026-10-14, Informe de IVA /
    // Retenciones feature). handleTax() derives the Tax from the
    // account (TaxRepository.findByCompanyIdAndAccount) and -- when
    // found -- recalculates that line's debit/credit from the
    // submitted taxBase, overriding whatever debit/credit the client
    // sent. These tests use a fresh, unbalanced-looking request on
    // purpose: the point is to prove the SERVER's calculated amount is
    // what ends up persisted/validated, not the client's.
    // ============================================================

    private Tax taxFixture(ChartOfAccounts account, String rate, String sign, boolean requiresBase, String minimumBase) {
        Tax tax = new Tax();
        tax.setId(900L);
        tax.setCompany(testCompany);
        tax.setCode("IVA19");
        tax.setName("IVA Generado 19%");
        tax.setType("IVA_GENERADO");
        tax.setCategory(com.erp.erp_cloud.enums.TaxCategory.IVA);
        tax.setRate(new BigDecimal(rate));
        tax.setRequiresBase(requiresBase);
        tax.setMinimumBase(minimumBase != null ? new BigDecimal(minimumBase) : BigDecimal.ZERO);
        tax.setSign(sign);
        tax.setActive(true);
        tax.setAccount(account);
        return tax;
    }

    @Test
    @DisplayName("create() on a tax-linked account computes debit/credit from the submitted base, ignoring the client's own debit/credit")
    void create_taxLinkedAccount_calculatesAmountFromBase() {
        Tax tax = taxFixture(creditAccount, "19", "C", true, null);
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.of(tax));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        // Client sends a bogus credit of 100.00, but the server must
        // ignore it and compute 1,000,000 * 19% = 190,000 instead.
        request.getItems().get(1).setTaxBase(new BigDecimal("1000000"));
        request.getItems().get(0).setDebit(new BigDecimal("190000"));
        request.getItems().get(0).setCredit(BigDecimal.ZERO);

        JournalEntryResponseDTO result = service.create(request);

        JournalEntryResponseDTO.ItemResponse taxItem = result.getItems().get(1);
        assertThat(taxItem.getCredit()).isEqualByComparingTo("190000.00");
        assertThat(taxItem.getDebit()).isEqualByComparingTo("0.00");
        assertThat(taxItem.getTaxId()).isEqualTo(900L);
        assertThat(taxItem.getTaxBase()).isEqualByComparingTo("1000000");
    }

    @Test
    @DisplayName("C5: uses the rate valid on the entry date (tax_rates), not the latest one, and stores it on the line")
    void create_taxLinkedAccount_usesRateValidOnEntryDate() {
        Tax tax = taxFixture(creditAccount, "19", "C", true, null);
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.of(tax));
        when(taxRepository.findRatesOnOrBefore(org.mockito.ArgumentMatchers.eq(COMPANY_ID),
                org.mockito.ArgumentMatchers.eq(900L), org.mockito.ArgumentMatchers.any(LocalDate.class),
                org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of(new BigDecimal("16")));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(1).setTaxBase(new BigDecimal("1000000"));
        request.getItems().get(0).setDebit(new BigDecimal("160000"));
        request.getItems().get(0).setCredit(BigDecimal.ZERO);

        JournalEntryResponseDTO result = service.create(request);

        JournalEntryResponseDTO.ItemResponse taxItem = result.getItems().get(1);
        assertThat(taxItem.getCredit()).isEqualByComparingTo("160000.00");
        assertThat(taxItem.getTaxRate()).isEqualByComparingTo("16");
    }

    @Test
    @DisplayName("create() rejects a tax-linked line with no base when the Tax requires one")
    void create_taxLinkedAccount_missingBase_throws() {
        Tax tax = taxFixture(creditAccount, "19", "C", true, null);
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.of(tax));

        JournalEntryRequest request = balancedRequest(LocalDate.now());

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("requires a taxable base");
    }

    @Test
    @DisplayName("create() rejects a tax-linked line whose base is below the Tax's configured minimum")
    void create_taxLinkedAccount_baseBelowMinimum_throws() {
        // A base below minimumBase can't just compute to a $0
        // debit/credit -- every line must carry exactly one nonzero
        // side (validateItemAmounts()), so handleTax() rejects this
        // case directly instead of producing a degenerate 0/0 line that
        // would otherwise fail later with a confusing generic message.
        Tax tax = taxFixture(creditAccount, "19", "C", true, "500000");
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.of(tax));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(1).setTaxBase(new BigDecimal("100000"));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("below")
                .hasMessageContaining("minimum");
    }

    @Test
    @DisplayName("create() rejects an inactive Tax linked to the account")
    void create_taxLinkedAccount_inactiveTax_throws() {
        Tax tax = taxFixture(creditAccount, "19", "C", true, null);
        tax.setActive(false);
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.of(tax));

        JournalEntryRequest request = balancedRequest(LocalDate.now());
        request.getItems().get(1).setTaxBase(new BigDecimal("1000000"));

        assertThatThrownBy(() -> service.create(request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("inactive");
    }

    @Test
    @DisplayName("create() leaves a non-tax-linked account's debit/credit exactly as submitted")
    void create_accountNotTaxLinked_leavesAmountsUnchanged() {
        when(taxRepository.findByCompanyIdAndAccount(COMPANY_ID, creditAccount)).thenReturn(Optional.empty());

        JournalEntryResponseDTO result = service.create(balancedRequest(LocalDate.now()));

        assertThat(result.getItems().get(1).getCredit()).isEqualByComparingTo("100.00");
        assertThat(result.getItems().get(1).getTaxId()).isNull();
    }

    // ============================================================
    // annul()
    // ============================================================

    private JournalEntryRequest.AnnulmentRequest annulmentRequest(String reason) {
        JournalEntryRequest.AnnulmentRequest req = new JournalEntryRequest.AnnulmentRequest();
        req.setReason(reason);
        return req;
    }

    // Bloque A fase 3 (2026-11-24): ANULACION reserved type for the reverse.
    private DocumentType reversalDocType() {
        DocumentType dt = new DocumentType();
        dt.setId(77L);
        dt.setCode("ANULACION");
        dt.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.REVERSAL);
        dt.setPrefix("ANU");
        dt.setCompany(testCompany);
        when(docTypeService.findOrCreateReversalDocumentType(COMPANY_ID)).thenReturn(dt);
        when(docTypeService.getNextConsecutive(77L)).thenReturn(1L);
        return dt;
    }

    @Test
    @DisplayName("annul() leaves the original intact and posts an ANULACION reverse on the same date")
    void annul_success_createsReverseAndKeepsOriginal() {
        DocumentType anulacion = reversalDocType();
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryResponseDTO result = service.annul(999L, annulmentRequest("Posted in error"));

        // Original: marked annulled, lines and description untouched.
        assertThat(entry.isAnnulled()).isTrue();
        assertThat(entry.getAnnulmentReason()).isEqualTo("Posted in error");
        assertThat(entry.getDescription()).isEqualTo("Original description");
        assertThat(entry.getItems().get(0).getDebit()).isEqualByComparingTo("100.00");
        assertThat(entry.getItems().get(1).getCredit()).isEqualByComparingTo("100.00");

        // Reverse: reserved type, own consecutive, same date, amounts swapped.
        JournalEntry reversal = entry.getReversalEntry();
        assertThat(reversal).isNotNull();
        assertThat(reversal.getDocumentType()).isSameAs(anulacion);
        assertThat(reversal.getDocumentNumber()).isEqualTo("ANU-1");
        assertThat(reversal.getEntryDate()).isEqualTo(entry.getEntryDate());
        assertThat(reversal.getReversalOf()).isSameAs(entry);
        assertThat(reversal.isReversal()).isTrue();
        assertThat(reversal.getOrigin()).isEqualTo(com.erp.erp_cloud.enums.EntryOrigin.SYSTEM); // C1
        assertThat(reversal.getDescription()).isEqualTo("Anulación de FV-1: Posted in error");
        assertThat(reversal.getItems()).hasSize(2);
        assertThat(reversal.getItems().get(0).getAccount()).isSameAs(debitAccount);
        assertThat(reversal.getItems().get(0).getDebit()).isEqualByComparingTo("0.00");
        assertThat(reversal.getItems().get(0).getCredit()).isEqualByComparingTo("100.00");
        assertThat(reversal.getItems().get(1).getDebit()).isEqualByComparingTo("100.00");
        assertThat(reversal.getItems().get(1).getCredit()).isEqualByComparingTo("0.00");

        // Response: annulment fields and the link to the reverse.
        assertThat(result.isAnnulled()).isTrue();
        assertThat(result.getAnnulmentReason()).isEqualTo("Posted in error");
        assertThat(result.getAnnulledAt()).isNotNull();
        assertThat(result.getReversalDocumentNumber()).isEqualTo("ANU-1");
    }

    @Test
    @DisplayName("annul() records the authenticated user in annulledBy (Bloque 0.2)")
    void annul_recordsAuthenticatedUser() {
        reversalDocType();
        UserPrincipal principal = new UserPrincipal(7L, "contador@firma.com", "x", "Contador", COMPANY_ID, List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        service.annul(999L, annulmentRequest("Posted in error"));

        assertThat(entry.getAnnulledBy()).isEqualTo("contador@firma.com");
    }

    @Test
    @DisplayName("annul() without an authenticated user records 'system', never NULL")
    void annul_withoutAuthentication_recordsSystem() {
        reversalDocType();
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        service.annul(999L, annulmentRequest("x"));

        assertThat(entry.getAnnulledBy()).isEqualTo("system");
    }

    @Test
    @DisplayName("annul() refuses to annul a reverse (ANULACION) entry")
    void annul_reversalEntry_throws() {
        JournalEntry original = existingEntry(LocalDate.now());
        JournalEntry reversal = existingEntry(LocalDate.now());
        reversal.setId(1000L);
        reversal.setReversalOf(original);
        when(repository.findById(1000L)).thenReturn(Optional.of(reversal));

        assertThatThrownBy(() -> service.annul(1000L, annulmentRequest("x")))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo("REVERSAL_ENTRY_IMMUTABLE"));
        verify(docTypeService, never()).findOrCreateReversalDocumentType(any());
    }

    @Test
    @DisplayName("update() refuses to edit a reverse (ANULACION) entry")
    void update_reversalEntry_throws() {
        JournalEntry reversal = existingEntry(LocalDate.now());
        reversal.setReversalOf(existingEntry(LocalDate.now()));
        when(repository.findById(999L)).thenReturn(Optional.of(reversal));

        assertThatThrownBy(() -> service.update(999L, balancedRequest(reversal.getEntryDate())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo("REVERSAL_ENTRY_IMMUTABLE"));
    }

    @Test
    @DisplayName("create() rejects ANULACION as a manually-chosen document type")
    void create_reversalDocType_throws() {
        testDocType.setCode("ANULACION");
        testDocType.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.REVERSAL);

        assertThatThrownBy(() -> service.create(balancedRequest(LocalDate.now())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex ->
                        assertThat(ex.getErrorCode()).isEqualTo("REVERSAL_DOC_TYPE_RESERVED"));
    }

    @Test
    @DisplayName("annul() rejects an entry that is already annulled")
    void annul_alreadyAnnulled_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setAnnulled(true);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.annul(999L, annulmentRequest("x")))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("already annulled");
                    assertThat(ex.getErrorCode()).isEqualTo("ENTRY_ALREADY_ANNULLED");
                });
    }

    @Test
    @DisplayName("annul() rejects an inactive (deleted) entry")
    void annul_inactiveEntry_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setActive(false);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.annul(999L, annulmentRequest("x")))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("inactive");
                    assertThat(ex.getErrorCode()).isEqualTo("ENTRY_INACTIVE_IMMUTABLE");
                });
    }

    @Test
    @DisplayName("annul() rejects an entry id that doesn't exist")
    void annul_notFound_throwsResourceNotFound() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.annul(999L, annulmentRequest("x")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("annul() rejects an entry belonging to a different company")
    void annul_crossTenant_throwsResourceNotFound() {
        JournalEntry entry = existingEntry(LocalDate.now());
        Company otherCompany = new Company();
        otherCompany.setId(999L);
        entry.setCompany(otherCompany);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.annul(999L, annulmentRequest("x")))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("annul() propagates a closed-period rejection for the entry's own date")
    void annul_periodClosed_propagates() {
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));
        doThrow(new InvalidOperationException("The period is CLOSED."))
                .when(accountingPeriodService).validateDateIsOpen(entry.getEntryDate(), COMPANY_ID);

        assertThatThrownBy(() -> service.annul(999L, annulmentRequest("x")))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("CLOSED");
    }

    // ============================================================
    // update()
    // ============================================================

    @Test
    @DisplayName("update() replaces the line items and header fields")
    void update_success_replacesItems() {
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setDescription("Corrected description");
        request.getItems().get(0).setDebit(new BigDecimal("250.00"));
        request.getItems().get(1).setCredit(new BigDecimal("250.00"));

        JournalEntryResponseDTO result = service.update(999L, request);

        assertThat(result.getDescription()).isEqualTo("Corrected description");
        assertThat(result.getItems()).hasSize(2);
        assertThat(result.getItems().get(0).getDebit()).isEqualByComparingTo("250.00");
    }

    private ThirdParty inactiveThirdParty(Long id) {
        ThirdParty tp = new ThirdParty();
        tp.setId(id);
        tp.setCompany(testCompany);
        tp.setActive(false);
        tp.setDocumentNumber("900" + id);
        tp.setBusinessName("TERCERO INACTIVO " + id);
        when(thirdPartyRepository.findById(id)).thenReturn(Optional.of(tp));
        return tp;
    }

    @Test
    @DisplayName("update() saves the previous version before changing anything (Bloque A)")
    void update_recordsPreviousVersion() {
        JournalEntry entry = existingEntry(LocalDate.now());
        String originalDescription = entry.getDescription();
        when(repository.findById(999L)).thenReturn(Optional.of(entry));
        ArgumentCaptor<JournalEntryResponseDTO> before = ArgumentCaptor.forClass(JournalEntryResponseDTO.class);

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setDescription("Corrected description");
        service.update(999L, request);

        verify(historyService).record(eq(entry), before.capture(), eq(JournalEntryHistory.ACTION_UPDATE));
        assertThat(before.getValue().getDescription()).isEqualTo(originalDescription);
    }

    @Test
    @DisplayName("annul() saves the entry as it was before annulling it (Bloque A)")
    void annul_recordsPreviousVersion() {
        // Fase 3: annul() now posts an ANULACION reverse, which needs its type.
        reversalDocType();
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));
        ArgumentCaptor<JournalEntryResponseDTO> before = ArgumentCaptor.forClass(JournalEntryResponseDTO.class);

        service.annul(999L, annulmentRequest("x"));

        verify(historyService).record(eq(entry), before.capture(), eq(JournalEntryHistory.ACTION_ANNUL));
        assertThat(before.getValue().isAnnulled()).isFalse();
    }

    @Test
    @DisplayName("update() of a stale copy saves no history either (Bloque A)")
    void update_staleVersion_recordsNothing() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setVersion(3L);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));
        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setVersion(2L);

        assertThatThrownBy(() -> service.update(999L, request)).isInstanceOf(InvalidOperationException.class);
        verify(historyService, never()).record(any(), any(), any());
    }

    @Test
    @DisplayName("update() rejects a stale copy: someone saved the entry after the client loaded it (Bloque A)")
    void update_staleVersion_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setVersion(3L);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setVersion(2L);

        assertThatThrownBy(() -> service.update(999L, request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("modified by another user");
        verify(repository, never()).saveAndFlush(any(JournalEntry.class));
    }

    @Test
    @DisplayName("update() always dirties the header, so the version goes up even when only lines change (Bloque A)")
    void update_linesOnly_touchesHeader() {
        JournalEntry entry = existingEntry(LocalDate.now());
        java.time.LocalDateTime before = java.time.LocalDateTime.now().minusDays(1);
        entry.setUpdatedAt(before);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        // same date and description as the entry: only the line amounts change
        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setDescription(entry.getDescription());
        request.getItems().get(0).setDebit(new BigDecimal("1500000.00"));
        request.getItems().get(1).setCredit(new BigDecimal("1500000.00"));

        service.update(999L, request);

        assertThat(entry.getUpdatedAt()).isAfter(before);
    }

    @Test
    @DisplayName("update() with the current version saves normally (Bloque A)")
    void update_currentVersion_saves() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setVersion(3L);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setVersion(3L);

        service.update(999L, request);

        verify(repository).saveAndFlush(entry);
    }

    @Test
    @DisplayName("create() with an idempotency key already used returns that entry and creates nothing (Bloque A)")
    void create_idempotentReplay_returnsExisting() {
        JournalEntry existing = existingEntry(LocalDate.now());
        existing.setIdempotencyKey("k-123");
        when(repository.findByCompanyIdAndIdempotencyKey(COMPANY_ID, "k-123")).thenReturn(Optional.of(existing));

        JournalEntryResponseDTO result = service.create(balancedRequest(LocalDate.now()), "k-123");

        assertThat(result.getId()).isEqualTo(999L);
        verify(repository, never()).save(any(JournalEntry.class));
        verify(docTypeService, never()).getNextConsecutive(any());
    }

    @Test
    @DisplayName("create() stores a new idempotency key on the entry (Bloque A)")
    void create_storesIdempotencyKey() {
        ArgumentCaptor<JournalEntry> captor = ArgumentCaptor.forClass(JournalEntry.class);

        service.create(balancedRequest(LocalDate.now()), "  k-456 ");

        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getIdempotencyKey()).isEqualTo("k-456");
    }

    @Test
    @DisplayName("update() keeps a third party that was already on the entry, even if it was deactivated later")
    void update_keepsInactiveThirdPartyAlreadyOnEntry() {
        debitAccount.setRequiresThirdParty(true);
        ThirdParty inactive = inactiveThirdParty(THIRD_PARTY_ID);
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.getItems().get(0).setThirdParty(inactive);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.getItems().get(0).setThirdPartyId(THIRD_PARTY_ID);
        request.setDescription("Corrected description");

        JournalEntryResponseDTO result = service.update(999L, request);

        assertThat(result.getDescription()).isEqualTo("Corrected description");
        assertThat(result.getItems().get(0).getThirdPartyId()).isEqualTo(THIRD_PARTY_ID);
    }

    @Test
    @DisplayName("update() still rejects adding an inactive third party that was NOT on the entry")
    void update_rejectsNewInactiveThirdParty() {
        debitAccount.setRequiresThirdParty(true);
        inactiveThirdParty(THIRD_PARTY_ID);
        JournalEntry entry = existingEntry(LocalDate.now());   // no third party on its lines
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.getItems().get(0).setThirdPartyId(THIRD_PARTY_ID);

        assertThatThrownBy(() -> service.update(999L, request))
                .isInstanceOf(InvalidOperationException.class)
                .satisfies(ex -> assertThat(((InvalidOperationException) ex).getErrorCode())
                        .isEqualTo("THIRD_PARTY_INACTIVE"));
    }

    @Test
    @DisplayName("update() rejects editing an annulled entry (REGRESSION GUARD)")
    void update_annulledEntry_throws() {
        // BUG FIX GUARD: update() previously had no check for isAnnulled() at
        // all, so editing an annulled entry would silently overwrite the
        // zeroed items annul() set, undoing its neutralization guarantee.
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setAnnulled(true);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.update(999L, balancedRequest(entry.getEntryDate())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("annulled");
                    assertThat(ex.getErrorCode()).isEqualTo("ENTRY_ANNULLED_IMMUTABLE");
                });
    }

    // ───────── C2 (2026-12-04): LedgerPostingService ─────────

    @Test
    @DisplayName("C2: the consecutive is taken only after every line validated (F1-22)")
    void create_takesConsecutiveAfterValidation() {
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(accountRepository, docTypeService, repository);

        service.create(balancedRequest(LocalDate.now()));

        order.verify(accountRepository, org.mockito.Mockito.atLeastOnce()).findById(any());
        order.verify(docTypeService).getNextConsecutive(DOC_TYPE_ID);
        order.verify(repository).save(any(JournalEntry.class));
    }

    @Test
    @DisplayName("C2: the ledger rejects a summary account and an account of another company")
    void ledger_rejectsNonPostingAndForeignAccounts() {
        LedgerPostingService ledger = new LedgerPostingService(repository, docTypeService, accountingPeriodService);

        ChartOfAccounts summary = plainAccount(301L, "1105");
        summary.setPostingAccount(false);
        JournalEntry withSummary = ledgerEntry(summary, creditAccount);
        assertThatThrownBy(() -> ledger.post(withSummary, LedgerPostingService.PeriodRule.MUST_BE_OPEN))
                .isInstanceOfSatisfying(InvalidOperationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo("LEDGER_ACCOUNT_NOT_POSTING"));

        Company other = new Company();
        other.setId(COMPANY_ID + 1);
        ChartOfAccounts foreign = plainAccount(302L, "110510");
        foreign.setCompany(other);
        JournalEntry withForeign = ledgerEntry(foreign, creditAccount);
        assertThatThrownBy(() -> ledger.post(withForeign, LedgerPostingService.PeriodRule.MUST_BE_OPEN))
                .isInstanceOfSatisfying(InvalidOperationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo("LEDGER_ACCOUNT_OTHER_COMPANY"));

        verify(docTypeService, never()).getNextConsecutive(any());
        verify(repository, never()).save(any(JournalEntry.class));
    }

    @Test
    @DisplayName("C2: the ledger checks the period, except for the year-end closing")
    void ledger_periodRule() {
        LedgerPostingService ledger = new LedgerPostingService(repository, docTypeService, accountingPeriodService);
        doThrow(new InvalidOperationException("closed", "ACCOUNTING_PERIOD_CLOSED"))
                .when(accountingPeriodService).validateDateIsOpen(any(), eq(COMPANY_ID));

        assertThatThrownBy(() -> ledger.post(ledgerEntry(debitAccount, creditAccount),
                LedgerPostingService.PeriodRule.MUST_BE_OPEN))
                .isInstanceOf(InvalidOperationException.class);

        JournalEntry closing = ledger.post(ledgerEntry(debitAccount, creditAccount),
                LedgerPostingService.PeriodRule.YEAR_END_CLOSING);
        assertThat(closing.getDocumentNumber()).isEqualTo("FV-1");
    }

    private JournalEntry ledgerEntry(ChartOfAccounts debit, ChartOfAccounts credit) {
        JournalEntry e = new JournalEntry();
        e.setCompany(testCompany);
        e.setDocumentType(testDocType);
        e.setEntryDate(LocalDate.now());
        JournalEntryItem d = new JournalEntryItem();
        d.setAccount(debit);
        d.setDebit(new BigDecimal("50.00"));
        d.setCredit(BigDecimal.ZERO);
        e.addItem(d);
        JournalEntryItem c = new JournalEntryItem();
        c.setAccount(credit);
        c.setDebit(BigDecimal.ZERO);
        c.setCredit(new BigDecimal("50.00"));
        e.addItem(c);
        return e;
    }

    // ───────── Bitácora general (2026-12-04) ─────────

    @Test
    @DisplayName("Bitácora: crear, editar y anular quedan registrados con quién, qué y el antes/después")
    void audit_createUpdateAnnul() {
        org.mockito.ArgumentCaptor<com.erp.erp_cloud.audit.AuditEvent> events =
                org.mockito.ArgumentCaptor.forClass(com.erp.erp_cloud.audit.AuditEvent.class);

        service.create(balancedRequest(LocalDate.now()));

        JournalEntry existing = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(existing));
        service.update(999L, balancedRequest(existing.getEntryDate()));

        JournalEntry toAnnul = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(toAnnul));
        reversalDocType();
        service.annul(999L, annulmentRequest("Digitado dos veces"));

        verify(audit, org.mockito.Mockito.times(3)).record(events.capture());
        List<com.erp.erp_cloud.audit.AuditEvent> recorded = events.getAllValues();
        assertThat(recorded).extracting(com.erp.erp_cloud.audit.AuditEvent::action).containsExactly(
                com.erp.erp_cloud.audit.AuditAction.CREATE,
                com.erp.erp_cloud.audit.AuditAction.UPDATE,
                com.erp.erp_cloud.audit.AuditAction.ANNUL);
        assertThat(recorded.get(0).after()).isNotNull();
        assertThat(recorded.get(1).before()).isNotNull();
        assertThat(recorded.get(1).after()).isNotNull();
        assertThat(recorded.get(2).reason()).isEqualTo("Digitado dos veces");
        assertThat(recorded.get(2).entityLabel()).isEqualTo("FV-1");
    }

    @Test
    @DisplayName("C1: an entry posted by another module cannot be edited, annulled or duplicated here")
    void moduleEntry_isImmutableFromAccounting() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setOrigin(com.erp.erp_cloud.enums.EntryOrigin.MODULE);
        entry.setSourceModule("INVOICING");
        entry.setSourceDocumentId("FE-1001");
        entry.setSourceEventType("ISSUED");
        entry.setSourceVersion(1);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest.DuplicateRequest dup = new JournalEntryRequest.DuplicateRequest();
        dup.setEntryDate(LocalDate.now());

        for (org.assertj.core.api.ThrowableAssert.ThrowingCallable call : List.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(
                () -> service.update(999L, balancedRequest(entry.getEntryDate())),
                () -> service.annul(999L, annulmentRequest("x")),
                () -> service.duplicate(999L, dup))) {
            assertThatThrownBy(call)
                    .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                        assertThat(ex.getErrorCode()).isEqualTo("ENTRY_FROM_MODULE_IMMUTABLE");
                        assertThat(ex.getMessage()).contains("INVOICING");
                    });
        }
        verify(repository, never()).save(any(JournalEntry.class));
    }

    @Test
    @DisplayName("C1: a new entry is MANUAL by default")
    void origin_defaults() {
        assertThat(new JournalEntry().getOrigin()).isEqualTo(com.erp.erp_cloud.enums.EntryOrigin.MANUAL);
    }

    @Test
    @DisplayName("update() rejects editing a year-end closing entry (CIERRE) (REGRESSION GUARD)")
    void update_closingEntry_throws() {
        // NEW (2026-10-12, user request): a CIERRE entry is auto-generated
        // by AccountingPeriodService.closeYear() and must never be
        // hand-edited -- doing so would desync it from the closing
        // calculation it represents. Mirrors the annulled/inactive guards.
        JournalEntry entry = existingEntry(LocalDate.now());
        DocumentType closingType = new DocumentType();
        closingType.setId(99L);
        closingType.setCode("CIERRE");
        closingType.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.CLOSING);
        closingType.setCompany(testCompany);
        entry.setDocumentType(closingType);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.update(999L, balancedRequest(entry.getEntryDate())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("closing");
                    assertThat(ex.getErrorCode()).isEqualTo("CLOSING_ENTRY_IMMUTABLE");
                });
    }

    @Test
    @DisplayName("update() allows hand-editing the opening-balance entry (APERTURA) -- user decision 2026-11-19")
    void update_openingEntry_isEditable() {
        // Unlike CIERRE (update_closingEntry_throws above), the APERTURA
        // entry from the SIEWIN migration can be adjusted by hand.
        JournalEntry entry = existingEntry(LocalDate.now());
        DocumentType openingType = new DocumentType();
        openingType.setId(98L);
        openingType.setCode("APERTURA");
        openingType.setSystemKind(com.erp.erp_cloud.enums.DocumentTypeSystemKind.OPENING);
        openingType.setCompany(testCompany);
        entry.setDocumentType(openingType);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.setDescription("Ajuste manual de apertura");

        JournalEntryResponseDTO result = service.update(999L, request);

        assertThat(result.getDescription()).isEqualTo("Ajuste manual de apertura");
    }

    @Test
    @DisplayName("update() rejects editing an inactive entry (REGRESSION GUARD)")
    void update_inactiveEntry_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        entry.setActive(false);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.update(999L, balancedRequest(entry.getEntryDate())))
                .isInstanceOfSatisfying(InvalidOperationException.class, ex -> {
                    assertThat(ex.getMessage()).contains("inactive");
                    assertThat(ex.getErrorCode()).isEqualTo("ENTRY_INACTIVE_IMMUTABLE");
                });
    }

    @Test
    @DisplayName("update() rejects an id that doesn't exist")
    void update_notFound_throwsResourceNotFound() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update(999L, balancedRequest(LocalDate.now())))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("update() rejects an unbalanced replacement request")
    void update_unbalanced_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(entry.getEntryDate());
        request.getItems().get(1).setCredit(new BigDecimal("50.00"));

        assertThatThrownBy(() -> service.update(999L, request))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("unbalanced");
    }

    @Test
    @DisplayName("update() re-validates date range and period only when the entry date actually changes")
    void update_dateChanged_validatesNewDate() {
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(LocalDate.now().plusDays(1)); // future date

        assertThatThrownBy(() -> service.update(999L, request))
                .isInstanceOf(InvalidOperationException.class);
    }

    @Test
    @DisplayName("update() does not re-validate the date window when the entry date is unchanged, even if that date would now fail validation")
    void update_dateUnchanged_skipsDateValidation() {
        LocalDate futureDate = LocalDate.now().plusDays(5); // would fail validateEntryDate() if re-checked (future date)
        JournalEntry entry = existingEntry(futureDate);
        when(repository.findById(999L)).thenReturn(Optional.of(entry));

        JournalEntryRequest request = balancedRequest(futureDate); // same date, unchanged

        JournalEntryResponseDTO result = service.update(999L, request);

        assertThat(result).isNotNull();
    }

    @Test
    @DisplayName("update() rejects editing an entry whose own (existing) period is closed, even if the date is unchanged")
    void update_existingPeriodClosed_throws() {
        JournalEntry entry = existingEntry(LocalDate.now());
        when(repository.findById(999L)).thenReturn(Optional.of(entry));
        doThrow(new InvalidOperationException("The period is CLOSED."))
                .when(accountingPeriodService).validateDateIsOpen(entry.getEntryDate(), COMPANY_ID);

        assertThatThrownBy(() -> service.update(999L, balancedRequest(entry.getEntryDate())))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("CLOSED");
    }

    // ============================================================
    // Trial Balance reports -- regression coverage for a bug where
    // companyName was never populated (builder simply omitted it) and
    // generatedAt was a bare LocalDate, so exported PDF/Excel headers
    // (which need company name + generation date AND time) had no
    // company to show and no time component.
    // ============================================================

    @Test
    @DisplayName("getTrialBalanceReport() populates companyName and a generatedAt with a time component")
    void getTrialBalanceReport_populatesCompanyNameAndGeneratedAt() {
        testCompany.setLegalName("ERP Demo Company S.A.S.");
        when(accountRepository.getTrialBalance(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());

        var report = service.getTrialBalanceReport(LocalDate.now());

        assertThat(report.getCompanyName()).isEqualTo("ERP Demo Company S.A.S.");
        assertThat(report.getGeneratedAt()).isNotNull();
    }

    @Test
    @DisplayName("getTrialBalanceDetailed() populates companyName and a generatedAt with a time component")
    void getTrialBalanceDetailed_populatesCompanyNameAndGeneratedAt() {
        testCompany.setLegalName("ERP Demo Company S.A.S.");
        LocalDate start = LocalDate.now().minusDays(30);
        LocalDate end = LocalDate.now();
        when(accountRepository.getOpeningBalances(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());
        when(accountRepository.getPeriodActivity(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());
        when(accountRepository.findByCompanyIdAndActiveTrueOrderByCodeAsc(COMPANY_ID))
                .thenReturn(new ArrayList<>());

        var report = service.getTrialBalanceDetailed(start, end);

        assertThat(report.getCompanyName()).isEqualTo("ERP Demo Company S.A.S.");
        assertThat(report.getGeneratedAt()).isNotNull();
    }

    // ============================================================
    // getTrialBalanceDetailed() -- hierarchical "Balance de Prueba"
    // (2026-09-29): rebuilt to show every level of the chart of
    // accounts, not just leaf/posting accounts, each with its own
    // opening/period/closing rollup. These pin the rollup and
    // double-counting-avoidance logic, since the repository queries
    // themselves are mocked and can't exercise the real HQL.
    // ============================================================

    @Test
    @DisplayName("getTrialBalanceDetailed() rolls up header accounts' totals from their leaf descendants, without double-counting the grand total")
    void getTrialBalanceDetailed_rollsUpHeaderTotalsFromLeafDescendants() {
        LocalDate start = LocalDate.now().minusDays(30);
        LocalDate end = LocalDate.now();

        // 11 (class header) -> 1105 (group header) -> 110501 / 110502 (two leaves)
        ChartOfAccounts classHeader = hierarchyAccount("11", "Disponible", 1, null, AccountClass.ASSET, false);
        ChartOfAccounts groupHeader = hierarchyAccount("1105", "Caja", 2, classHeader, AccountClass.ASSET, false);
        ChartOfAccounts leaf1 = hierarchyAccount("110501", "Caja General", 3, groupHeader, AccountClass.ASSET, true);
        ChartOfAccounts leaf2 = hierarchyAccount("110502", "Caja Menor", 3, groupHeader, AccountClass.ASSET, true);

        when(accountRepository.findByCompanyIdAndActiveTrueOrderByCodeAsc(COMPANY_ID))
                .thenReturn(List.of(classHeader, groupHeader, leaf1, leaf2));
        when(accountRepository.getOpeningBalances(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(
                        new Object[]{"110501", new BigDecimal("1000.00")},
                        new Object[]{"110502", new BigDecimal("500.00")}
                ));
        when(accountRepository.getPeriodActivity(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(List.of(
                        new Object[]{"110501", "Caja General", AccountClass.ASSET, false,
                                new BigDecimal("200.00"), new BigDecimal("50.00")},
                        new Object[]{"110502", "Caja Menor", AccountClass.ASSET, false,
                                new BigDecimal("0.00"), new BigDecimal("100.00")}
                ));

        var report = service.getTrialBalanceDetailed(start, end);

        // Both header levels show the SUM of the two leaves, not just
        // their own (nonexistent) direct postings.
        var byCode = report.getLines().stream()
                .collect(java.util.stream.Collectors.toMap(
                        com.erp.erp_cloud.dto.reports.financial.TrialBalanceLineDetailed::getAccountCode,
                        line -> line));
        assertThat(byCode).containsKeys("11", "1105", "110501", "110502");

        assertThat(byCode.get("11").getOpeningBalance()).isEqualByComparingTo("1500.00");
        assertThat(byCode.get("11").getPeriodDebit()).isEqualByComparingTo("200.00");
        assertThat(byCode.get("11").getPeriodCredit()).isEqualByComparingTo("150.00");
        assertThat(byCode.get("11").getClosingBalance()).isEqualByComparingTo("1550.00");
        assertThat(byCode.get("11").isPostingAccount()).isFalse();
        assertThat(byCode.get("11").getLevel()).isEqualTo(1);

        assertThat(byCode.get("1105").getClosingBalance()).isEqualByComparingTo("1550.00");
        assertThat(byCode.get("1105").isPostingAccount()).isFalse();

        assertThat(byCode.get("110501").getClosingBalance()).isEqualByComparingTo("1150.00");
        assertThat(byCode.get("110501").isPostingAccount()).isTrue();
        assertThat(byCode.get("110502").getClosingBalance()).isEqualByComparingTo("400.00");

        // Grand total counts each LEAF once -- NOT tripled by also
        // summing the two header rows that carry the same numbers.
        assertThat(report.getTotalOpeningBalance()).isEqualByComparingTo("1500.00");
        assertThat(report.getTotalPeriodDebit()).isEqualByComparingTo("200.00");
        assertThat(report.getTotalPeriodCredit()).isEqualByComparingTo("150.00");
        assertThat(report.getTotalClosingBalance()).isEqualByComparingTo("1550.00");
    }

    @Test
    @DisplayName("getTrialBalanceDetailed() omits accounts (header or leaf) whose opening balance, period activity and closing balance are all zero")
    void getTrialBalanceDetailed_skipsAccountsWithNothingToShow() {
        LocalDate start = LocalDate.now().minusDays(30);
        LocalDate end = LocalDate.now();

        ChartOfAccounts unusedHeader = hierarchyAccount("13", "Deudores", 1, null, AccountClass.ASSET, false);
        ChartOfAccounts unusedLeaf = hierarchyAccount("130501", "Clientes Nacionales", 2, unusedHeader, AccountClass.ASSET, true);

        when(accountRepository.findByCompanyIdAndActiveTrueOrderByCodeAsc(COMPANY_ID))
                .thenReturn(List.of(unusedHeader, unusedLeaf));
        when(accountRepository.getOpeningBalances(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());
        when(accountRepository.getPeriodActivity(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());

        var report = service.getTrialBalanceDetailed(start, end);

        assertThat(report.getLines()).isEmpty();
    }

    @Test
    @DisplayName("getTrialBalanceDetailed() still shows a leaf account with an opening balance but zero period activity")
    void getTrialBalanceDetailed_leafWithOpeningBalanceButNoPeriodActivityStillAppears() {
        // FIX (2026-09-29): getPeriodActivity() inner-joins to
        // JournalEntryItem, so an account with a carried-forward opening
        // balance but no postings in THIS period never showed up in the
        // old "iterate activities directly" version -- even though it
        // has a real, nonzero closing balance. Now the full active
        // chart drives the loop, so this case is no longer silently
        // dropped.
        LocalDate start = LocalDate.now().minusDays(30);
        LocalDate end = LocalDate.now();

        ChartOfAccounts leaf = hierarchyAccount("110501", "Caja General", 1, null, AccountClass.ASSET, true);

        when(accountRepository.findByCompanyIdAndActiveTrueOrderByCodeAsc(COMPANY_ID))
                .thenReturn(List.of(leaf));
        when(accountRepository.getOpeningBalances(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                // Single-element List.of(new Object[]{...}) is the classic Java
                // varargs ambiguity bug (infers List<Object> from the array's
                // own elements instead of a 1-element List<Object[]>) -- type
                // witness avoids it, same fix already applied elsewhere in
                // this codebase's tests.
                .thenReturn(List.<Object[]>of(new Object[]{"110501", new BigDecimal("750.00")}));
        when(accountRepository.getPeriodActivity(eq(COMPANY_ID), any(LocalDate.class), any(LocalDate.class)))
                .thenReturn(new ArrayList<>());

        var report = service.getTrialBalanceDetailed(start, end);

        assertThat(report.getLines()).hasSize(1);
        assertThat(report.getLines().get(0).getOpeningBalance()).isEqualByComparingTo("750.00");
        assertThat(report.getLines().get(0).getClosingBalance()).isEqualByComparingTo("750.00");
    }

    // ============================================================
    // listEntries() -- regression coverage for the 2026-09-10 fixes:
    // documentNumber search used to match only as a PREFIX while
    // description matched anywhere (the only inconsistent field in the
    // app), and there was no way to filter by document type at all.
    // These tests can't exercise the JPQL itself (the repository is
    // mocked, same as everywhere else in this file), but they pin the
    // service's contract with the repository so a future signature or
    // wiring change can't silently drop a filter again.
    // ============================================================

    @Test
    @DisplayName("listEntries() passes searchTerm, date range and documentTypeId straight through to the repository")
    void listEntries_passesAllFiltersToRepository() {
        Pageable pageable = PageRequest.of(0, 10);
        Page<JournalEntry> page = new PageImpl<>(List.of(existingEntry(LocalDate.now())));
        when(repository.searchEntries(
                eq(COMPANY_ID), eq("0045"), eq(LocalDate.of(2026, 1, 1)), eq(LocalDate.of(2026, 12, 31)),
                eq(3L), eq(pageable)
        )).thenReturn(page);

        Page<JournalEntryResponseDTO> result = service.listEntries(
                "0045", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), 3L, pageable
        );

        assertThat(result.getContent()).hasSize(1);
        verify(repository).searchEntries(
                eq(COMPANY_ID), eq("0045"), eq(LocalDate.of(2026, 1, 1)), eq(LocalDate.of(2026, 12, 31)),
                eq(3L), eq(pageable)
        );
    }

    @Test
    @DisplayName("listEntries() fills how many saved versions each entry has, with one lookup for the page (Bloque A)")
    void listEntries_fillsHistoryCount() {
        Pageable pageable = PageRequest.of(0, 10);
        when(repository.searchEntries(eq(COMPANY_ID), any(), any(), any(), any(), eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(existingEntry(LocalDate.now()))));
        when(historyService.countByEntry(eq(COMPANY_ID), any())).thenReturn(java.util.Map.of(999L, 2L));

        Page<JournalEntryResponseDTO> result = service.listEntries(null, null, null, null, pageable);

        assertThat(result.getContent().get(0).getHistoryCount()).isEqualTo(2L);
        verify(historyService).countByEntry(eq(COMPANY_ID), eq(List.of(999L)));
    }

    @Test
    @DisplayName("listEntries() passes a null documentTypeId through when no document type filter is requested")
    void listEntries_withoutDocumentTypeFilter_passesNull() {
        Pageable pageable = PageRequest.of(0, 10);
        Page<JournalEntry> page = new PageImpl<>(List.of(existingEntry(LocalDate.now())));
        when(repository.searchEntries(
                eq(COMPANY_ID), any(), any(), any(), eq((Long) null), eq(pageable)
        )).thenReturn(page);

        service.listEntries(null, null, null, null, pageable);

        verify(repository).searchEntries(
                eq(COMPANY_ID), eq((String) null), eq((LocalDate) null), eq((LocalDate) null), eq((Long) null), eq(pageable)
        );
    }
}
