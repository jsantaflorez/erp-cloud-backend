package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** C3 paso 1: queuing a module's journal entry (outbox). */
class PostingRequestServiceTest {

    private static final Long COMPANY_ID = 4L;

    @Mock private PostingRequestRepository repository;
    private PostingRequestService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        TenantContext.setCurrentTenant(COMPANY_ID);
        service = new PostingRequestService(repository, new ObjectMapper());
        when(repository.save(any(PostingRequest.class))).thenAnswer(inv -> {
            PostingRequest r = inv.getArgument(0);
            r.setId(77L);
            return r;
        });
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private static JournalEntryRequest entry() {
        JournalEntryRequest.ItemRequest debit = new JournalEntryRequest.ItemRequest();
        debit.setAccountId(10L);
        debit.setDebit(new BigDecimal("100.00"));
        JournalEntryRequest.ItemRequest credit = new JournalEntryRequest.ItemRequest();
        credit.setAccountId(20L);
        credit.setCredit(new BigDecimal("100.00"));
        JournalEntryRequest request = new JournalEntryRequest();
        request.setEntryDate(LocalDate.of(2026, 12, 5));
        request.setDocumentTypeId(3L);
        request.setDescription("Factura FV-1");
        request.setItems(List.of(debit, credit));
        return request;
    }

    @Test
    @DisplayName("enqueue() guarda la solicitud PENDING de la empresa, con el asiento en JSON")
    void enqueueSavesPendingRequest() {
        PostingRequest saved = service.enqueue(PostingSource.of("BILLING", "FV-1", "INVOICE_ISSUED"), entry());

        ArgumentCaptor<PostingRequest> captor = ArgumentCaptor.forClass(PostingRequest.class);
        verify(repository).save(captor.capture());
        PostingRequest r = captor.getValue();
        assertThat(saved.getId()).isEqualTo(77L);
        assertThat(r.getCompanyId()).isEqualTo(COMPANY_ID);
        assertThat(r.getStatus()).isEqualTo(PostingRequestStatus.PENDING);
        assertThat(r.getSourceModule()).isEqualTo("BILLING");
        assertThat(r.getSourceVersion()).isEqualTo(1);
        assertThat(r.getAttempts()).isZero();
        assertThat(r.getNextAttemptAt()).isNotNull();
        assertThat(r.getPayload()).contains("\"documentTypeId\":3").contains("Factura FV-1").contains("100.00");
    }

    @Test
    @DisplayName("enqueue() es idempotente: el mismo evento devuelve la solicitud ya guardada")
    void enqueueIsIdempotent() {
        PostingRequest existing = new PostingRequest();
        existing.setId(5L);
        when(repository.findByCompanyIdAndSourceModuleAndSourceDocumentIdAndSourceEventTypeAndSourceVersion(
                COMPANY_ID, "BILLING", "FV-1", "INVOICE_ISSUED", 1)).thenReturn(Optional.of(existing));

        PostingRequest result = service.enqueue(PostingSource.of("BILLING", "FV-1", "INVOICE_ISSUED"), entry());

        assertThat(result.getId()).isEqualTo(5L);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("enqueue() rechaza un asiento sin líneas")
    void enqueueRejectsEntryWithoutLines() {
        JournalEntryRequest empty = entry();
        empty.setItems(List.of());
        assertThatThrownBy(() -> service.enqueue(PostingSource.of("BILLING", "FV-1", "INVOICE_ISSUED"), empty))
                .isInstanceOfSatisfying(InvalidOperationException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo("LEDGER_ENTRY_WITHOUT_LINES"));
    }

    @Test
    @DisplayName("PostingSource exige módulo, documento y evento, con su largo máximo")
    void postingSourceValidates() {
        assertThatThrownBy(() -> PostingSource.of(" ", "FV-1", "INVOICE_ISSUED"))
                .isInstanceOf(InvalidOperationException.class);
        assertThatThrownBy(() -> PostingSource.of("BILLING", "x".repeat(65), "INVOICE_ISSUED"))
                .isInstanceOf(InvalidOperationException.class);
        assertThatThrownBy(() -> new PostingSource("BILLING", "FV-1", "INVOICE_ISSUED", 0))
                .isInstanceOf(InvalidOperationException.class);
        assertThat(PostingSource.of(" BILLING ", "FV-1", "INVOICE_ISSUED").module()).isEqualTo("BILLING");
    }
}
