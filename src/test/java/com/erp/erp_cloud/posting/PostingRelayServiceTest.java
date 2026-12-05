package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.JournalEntryResponseDTO;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.service.JournalEntryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/** C3 paso 2: what the relay does with each request. */
class PostingRelayServiceTest {

    private static final String PAYLOAD = "{\"entryDate\":\"2026-12-05\",\"documentTypeId\":3,\"items\":["
            + "{\"accountId\":10,\"debit\":100.00,\"credit\":0},{\"accountId\":20,\"debit\":0,\"credit\":100.00}]}";

    @Mock private PostingQueue queue;
    @Mock private PostingRequestRepository repository;
    @Mock private CompanyRepository companyRepository;
    @Mock private JournalEntryService journalEntryService;

    private PostingRelayService relay;
    private PostingRequest request;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        relay = new PostingRelayService(queue, repository, companyRepository, journalEntryService,
                new ObjectMapper(), TransactionOperations.withoutTransaction());
        request = new PostingRequest();
        request.setId(9L);
        request.setCompanyId(4L);
        request.setSourceModule("BILLING");
        request.setSourceDocumentId("FV-1");
        request.setSourceEventType("INVOICE_ISSUED");
        request.setSourceVersion(1);
        request.setPayload(PAYLOAD);
        request.setStatus(PostingRequestStatus.PENDING);
        request.setNextAttemptAt(LocalDateTime.now());
        Company company = new Company();
        company.setId(4L);
        when(queue.claimDue(anyInt())).thenReturn(List.of(9L));
        when(repository.findById(9L)).thenReturn(Optional.of(request));
        when(companyRepository.findById(4L)).thenReturn(Optional.of(company));
        when(repository.save(any(PostingRequest.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("Contabiliza y marca POSTED con el comprobante")
    void postsAndMarksPosted() {
        JournalEntryResponseDTO dto = new JournalEntryResponseDTO();
        dto.setId(500L);
        when(journalEntryService.createFromModule(any(), any())).thenReturn(dto);

        PostingRelayService.RelayResult result = relay.runOnce(50);

        assertThat(result.posted()).isEqualTo(1);
        assertThat(request.getStatus()).isEqualTo(PostingRequestStatus.POSTED);
        assertThat(request.getJournalEntryId()).isEqualTo(500L);
        assertThat(request.getAttempts()).isEqualTo(1);
        assertThat(request.getPostedAt()).isNotNull();
    }

    @Test
    @DisplayName("Una regla de negocio (mes cerrado) deja FAILED con el motivo, sin reintento automático")
    void businessRuleFails() {
        when(journalEntryService.createFromModule(any(), any()))
                .thenThrow(new InvalidOperationException("The period 2026-12 is CLOSED.", "ACCOUNTING_PERIOD_CLOSED"));

        PostingRelayService.RelayResult result = relay.runOnce(50);

        assertThat(result.failed()).isEqualTo(1);
        assertThat(request.getStatus()).isEqualTo(PostingRequestStatus.FAILED);
        assertThat(request.getLastErrorCode()).isEqualTo("ACCOUNTING_PERIOD_CLOSED");
        assertThat(request.getJournalEntryId()).isNull();
    }

    @Test
    @DisplayName("Un error inesperado vuelve a PENDING con espera; al quinto intento queda FAILED")
    void unexpectedErrorRetriesThenFails() {
        when(journalEntryService.createFromModule(any(), any())).thenThrow(new IllegalStateException("db busy"));

        LocalDateTime before = LocalDateTime.now();
        PostingRelayService.RelayResult first = relay.runOnce(50);
        assertThat(first.retrying()).isEqualTo(1);
        assertThat(request.getStatus()).isEqualTo(PostingRequestStatus.PENDING);
        assertThat(request.getNextAttemptAt()).isAfter(before.plusSeconds(50));

        request.setAttempts(PostingRelayService.MAX_ATTEMPTS - 1);
        PostingRelayService.RelayResult last = relay.runOnce(50);
        assertThat(last.failed()).isEqualTo(1);
        assertThat(request.getStatus()).isEqualTo(PostingRequestStatus.FAILED);
        assertThat(request.getLastErrorCode()).isEqualTo("UNEXPECTED_ERROR");
    }

    @Test
    @DisplayName("Un JSON ilegible queda FAILED con INVALID_POSTING_PAYLOAD")
    void unreadablePayloadFails() {
        request.setPayload("{not json");
        relay.runOnce(50);
        assertThat(request.getStatus()).isEqualTo(PostingRequestStatus.FAILED);
        assertThat(request.getLastErrorCode()).isEqualTo("INVALID_POSTING_PAYLOAD");
    }
}
