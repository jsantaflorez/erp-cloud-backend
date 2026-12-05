package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.JournalEntryRepository;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** C3 paso 3: the inbox lists a company's requests and retries only failed ones. */
class PostingInboxServiceTest {

    private static final Long COMPANY_ID = 4L;
    private static final String PAYLOAD = "{\"entryDate\":\"2025-12-31\",\"documentTypeId\":1,\"description\":\"Demo\","
            + "\"items\":[{\"accountId\":4,\"debit\":1000.00,\"credit\":0},{\"accountId\":36,\"debit\":0,\"credit\":1000.00}]}";

    @Mock private PostingRequestRepository repository;
    @Mock private JournalEntryRepository journalEntryRepository;
    private PostingInboxService service;
    private PostingRequest failed;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        TenantContext.setCurrentTenant(COMPANY_ID);
        service = new PostingInboxService(repository, journalEntryRepository, new ObjectMapper());
        failed = new PostingRequest();
        failed.setId(5L);
        failed.setCompanyId(COMPANY_ID);
        failed.setSourceModule("DEMO");
        failed.setSourceDocumentId("FV-PRUEBA-2");
        failed.setSourceEventType("DEMO_ENTRY");
        failed.setSourceVersion(1);
        failed.setPayload(PAYLOAD);
        failed.setStatus(PostingRequestStatus.FAILED);
        failed.setAttempts(1);
        failed.setLastErrorCode("FISCAL_YEAR_CLOSED");
        failed.setNextAttemptAt(LocalDateTime.now().plusMinutes(5));
        when(repository.save(any(PostingRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("La bandeja muestra lo que el módulo quería contabilizar y los conteos por estado")
    void listShowsPayloadSummaryAndCounts() {
        when(repository.findByCompanyIdAndStatusOrderByIdDesc(eq(COMPANY_ID), eq(PostingRequestStatus.FAILED), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(failed)));
        when(repository.countByStatus(COMPANY_ID)).thenReturn(List.<Object[]>of(
                new Object[]{PostingRequestStatus.FAILED, 1L}, new Object[]{PostingRequestStatus.POSTED, 3L}));

        PostingInboxPageDTO page = service.list("failed", 0, 50);

        assertThat(page.items()).hasSize(1);
        PostingInboxItemDTO item = page.items().get(0);
        assertThat(item.amount()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(item.lines()).isEqualTo(2);
        assertThat(item.lastErrorCode()).isEqualTo("FISCAL_YEAR_CLOSED");
        assertThat(page.counts()).containsEntry("FAILED", 1L).containsEntry("POSTED", 3L).containsEntry("PENDING", 0L);
    }

    @Test
    @DisplayName("Reintentar deja la solicitud PENDING y vencida ya; el error anterior se conserva hasta el nuevo intento")
    void retryMovesFailedToPending() {
        when(repository.findByIdAndCompanyId(5L, COMPANY_ID)).thenReturn(Optional.of(failed));

        PostingInboxItemDTO item = service.retry(5L);

        assertThat(item.status()).isEqualTo("PENDING");
        assertThat(failed.getNextAttemptAt()).isBeforeOrEqualTo(LocalDateTime.now());
    }

    @Test
    @DisplayName("Solo se reintenta una FAILED, y solo de la propia empresa")
    void retryOnlyFailedOfOwnCompany() {
        failed.setStatus(PostingRequestStatus.POSTED);
        when(repository.findByIdAndCompanyId(5L, COMPANY_ID)).thenReturn(Optional.of(failed));
        assertThatThrownBy(() -> service.retry(5L))
                .isInstanceOfSatisfying(InvalidOperationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo("POSTING_REQUEST_NOT_FAILED"));

        when(repository.findByIdAndCompanyId(6L, COMPANY_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.retry(6L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
