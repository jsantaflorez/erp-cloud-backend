package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.security.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3 paso 2 against MySQL: the relay takes a due request (FOR UPDATE SKIP
 * LOCKED + lease) and, when the entry breaks a business rule (a document
 * type that does not exist), leaves it FAILED with the reason and no entry.
 */
@Tag("integration")
@SpringBootTest
class PostingRelayIntegrationTest {

    @Autowired private PostingRequestService requests;
    @Autowired private PostingRelayService relay;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private EntityManager em;
    @Autowired private PlatformTransactionManager txManager;

    private final String documentId = "test-" + UUID.randomUUID().toString().substring(0, 20);

    private Long companyId;

    @BeforeEach
    void createCompany() {
        companyId = TestCompanyFixture.create(em, txManager);
    }

    @AfterEach
    void cleanUp() {
        TenantContext.clear();
        jdbc.update("DELETE FROM posting_requests WHERE source_document_id = ?", documentId);
        TestCompanyFixture.delete(jdbc, companyId);
    }

    @Test
    @DisplayName("Una solicitud que rompe una regla queda FAILED con el motivo y sin comprobante")
    void failingRequestStaysInTheInbox() {
        TenantContext.setCurrentTenant(companyId);
        JournalEntryRequest.ItemRequest debit = new JournalEntryRequest.ItemRequest();
        debit.setAccountId(-1L);
        debit.setDebit(new BigDecimal("10.00"));
        JournalEntryRequest.ItemRequest credit = new JournalEntryRequest.ItemRequest();
        credit.setAccountId(-2L);
        credit.setCredit(new BigDecimal("10.00"));
        JournalEntryRequest entry = new JournalEntryRequest();
        entry.setEntryDate(LocalDate.now());
        entry.setDocumentTypeId(-999L);
        entry.setItems(List.of(debit, credit));
        new TransactionTemplate(txManager).executeWithoutResult(
                s -> requests.enqueue(PostingSource.of("TEST", documentId, "TEST_EVENT"), entry));
        TenantContext.clear();

        relay.runOnce(500);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, attempts, last_error_code, journal_entry_id FROM posting_requests "
                        + "WHERE source_document_id = ?", documentId);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(((Number) row.get("attempts")).intValue()).isEqualTo(1);
        assertThat((String) row.get("last_error_code")).isNotBlank();
        assertThat(row.get("journal_entry_id")).isNull();
    }
}
