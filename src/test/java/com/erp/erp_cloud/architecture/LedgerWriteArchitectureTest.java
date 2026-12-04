package com.erp.erp_cloud.architecture;

import com.erp.erp_cloud.repository.JournalEntryRepository;
import com.erp.erp_cloud.service.LedgerPostingService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * C2 (2026-12-04, audit F2-02): LedgerPostingService is the only class that
 * writes journal entries. Any other class that saves or deletes through
 * JournalEntryRepository (save, saveAll, saveAndFlush, delete...) skips the
 * ledger rules -- balance, posting accounts of the company, open period,
 * numbering -- so this test fails the build instead of letting a new module
 * or a quick fix open a second door.
 *
 * Reads are not restricted: reports and services may query the repository.
 */
class LedgerWriteArchitectureTest {

    private static final JavaClasses MAIN_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.erp.erp_cloud");

    @Test
    @DisplayName("C2: solo LedgerPostingService guarda o borra comprobantes")
    void onlyTheLedgerWritesJournalEntries() {
        ArchRule rule = noClasses()
                .that().doNotBelongToAnyOf(LedgerPostingService.class)
                .should().callMethodWhere(describe(
                        "a save/delete method of JournalEntryRepository",
                        (JavaMethodCall call) -> call.getTargetOwner().isAssignableTo(JournalEntryRepository.class)
                                && call.getName().matches("save.*|delete.*")))
                .because("every journal entry write must go through LedgerPostingService (C2, F2-02)");

        rule.check(MAIN_CLASSES);
    }
}
