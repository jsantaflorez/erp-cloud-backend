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
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** C3 paso 1: V19 applies, and a request is saved once, only inside the module's transaction. */
@Tag("integration")
@SpringBootTest
class PostingRequestIntegrationTest {

    @Autowired private PostingRequestService service;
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

    private static JournalEntryRequest entry() {
        JournalEntryRequest.ItemRequest debit = new JournalEntryRequest.ItemRequest();
        debit.setAccountId(1L);
        debit.setDebit(new BigDecimal("50.00"));
        JournalEntryRequest.ItemRequest credit = new JournalEntryRequest.ItemRequest();
        credit.setAccountId(2L);
        credit.setCredit(new BigDecimal("50.00"));
        JournalEntryRequest request = new JournalEntryRequest();
        request.setEntryDate(LocalDate.of(2026, 12, 5));
        request.setDocumentTypeId(1L);
        request.setItems(List.of(debit, credit));
        return request;
    }

    @Test
    @DisplayName("enqueue() fuera de una transacción se rechaza (el documento y su solicitud van juntos)")
    void enqueueRequiresTheModuleTransaction() {
        TenantContext.setCurrentTenant(companyId);
        assertThatThrownBy(() -> service.enqueue(PostingSource.of("TEST", documentId, "TEST_EVENT"), entry()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @DisplayName("Dentro de la transacción guarda una sola fila PENDING aunque se encole dos veces")
    void enqueueSavesOnce() {
        TenantContext.setCurrentTenant(companyId);
        TransactionTemplate tx = new TransactionTemplate(txManager);
        Long first = tx.execute(s -> service.enqueue(PostingSource.of("TEST", documentId, "TEST_EVENT"), entry()).getId());
        Long second = tx.execute(s -> service.enqueue(PostingSource.of("TEST", documentId, "TEST_EVENT"), entry()).getId());

        assertThat(second).isEqualTo(first);
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT COUNT(*) AS n, MAX(status) AS status, MAX(company_id) AS company FROM posting_requests "
                        + "WHERE source_document_id = ?", documentId);
        assertThat(((Number) row.get("n")).intValue()).isEqualTo(1);
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(((Number) row.get("company")).longValue()).isEqualTo(companyId);
    }
}
