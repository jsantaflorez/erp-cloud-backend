package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.ApiResponse;
import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.security.Perm;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * C3 -- ONLY for the developer's PC (not in the cloud: @Profile("!prod")).
 * There is no billing module yet, so this endpoint plays one: it queues a
 * simple two-line entry the way a module would, and can run the relay now
 * instead of waiting for the next minute.
 */
@RestController
@RequestMapping("/api/v1/dev/posting-demo")
@Profile("!prod")
public class PostingDemoController {

    /** What a pretend module document would post. documentId empty = a new one each time. */
    public record DemoRequest(Long documentTypeId, Long debitAccountId, Long creditAccountId,
                              BigDecimal amount, LocalDate entryDate, String documentId, String description) {
    }

    private final PostingRequestService requests;
    private final PostingRelayService relay;

    public PostingDemoController(PostingRequestService requests, PostingRelayService relay) {
        this.requests = requests;
        this.relay = relay;
    }

    @PostMapping
    @PreAuthorize(Perm.JOURNAL_ENTRY_CREATE)
    @Transactional
    @Operation(summary = "DEV: queue a demo module entry",
            description = "Only outside prod. Queues a two-line entry as module DEMO; the relay posts it.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> enqueue(@RequestBody DemoRequest body) {
        String documentId = body.documentId() == null || body.documentId().isBlank()
                ? "DEMO-" + UUID.randomUUID().toString().substring(0, 8) : body.documentId().trim();
        BigDecimal amount = body.amount() == null ? new BigDecimal("1000.00") : body.amount();

        JournalEntryRequest.ItemRequest debit = new JournalEntryRequest.ItemRequest();
        debit.setAccountId(body.debitAccountId());
        debit.setDebit(amount);
        debit.setDescription("Demo " + documentId);
        JournalEntryRequest.ItemRequest credit = new JournalEntryRequest.ItemRequest();
        credit.setAccountId(body.creditAccountId());
        credit.setCredit(amount);
        credit.setDescription("Demo " + documentId);

        JournalEntryRequest entry = new JournalEntryRequest();
        entry.setDocumentTypeId(body.documentTypeId());
        entry.setEntryDate(body.entryDate() == null ? LocalDate.now() : body.entryDate());
        entry.setDescription(body.description() == null || body.description().isBlank()
                ? "Asiento de prueba " + documentId : body.description());
        entry.setItems(List.of(debit, credit));

        PostingRequest queued = requests.enqueue(PostingSource.of("DEMO", documentId, "DEMO_ENTRY"), entry);
        return ResponseEntity.ok(new ApiResponse<>("Queued", true,
                Map.of("requestId", queued.getId(), "documentId", documentId, "status", queued.getStatus().name())));
    }

    @PostMapping("/run-relay")
    @PreAuthorize(Perm.JOURNAL_ENTRY_CREATE)
    @Operation(summary = "DEV: run the relay now", description = "Only outside prod. Posts the due requests of every company.")
    public ResponseEntity<ApiResponse<PostingRelayService.RelayResult>> runRelay() {
        return ResponseEntity.ok(new ApiResponse<>("Relay run", true, relay.runOnce(PostingRelayController.BATCH_SIZE)));
    }
}
