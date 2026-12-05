package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.security.UserPrincipal;
import com.erp.erp_cloud.service.base.TenantAwareService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

/**
 * C3 (auditoría F2-06 / F1-16): the ONE way a module asks Contabilidad for a
 * journal entry. Instead of posting inside its own request (where a closed
 * period would make the invoice fail too), the module calls enqueue() in
 * the same transaction that saves its document. The relay posts it later.
 *
 * Idempotent: the same source (module + document + event + version) is
 * queued once; asking again returns the request already saved. Together
 * with uk_je_source on journal_entries, a retry can never post twice.
 */
@Service
public class PostingRequestService extends TenantAwareService {

    private static final Logger log = LoggerFactory.getLogger(PostingRequestService.class);

    private final PostingRequestRepository repository;
    private final ObjectMapper mapper;

    public PostingRequestService(PostingRequestRepository repository, ObjectMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    /**
     * Queues the entry for the current company. MANDATORY: it must run
     * inside the module's transaction, so the document and its request are
     * saved together or not at all.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public PostingRequest enqueue(PostingSource source, JournalEntryRequest entry) {
        if (source == null) {
            throw new InvalidOperationException("Posting source is required.", "INVALID_POSTING_SOURCE");
        }
        if (entry == null || entry.getItems() == null || entry.getItems().isEmpty()) {
            throw new InvalidOperationException("The entry to post has no lines.", "LEDGER_ENTRY_WITHOUT_LINES");
        }
        Long companyId = currentTenantId();

        var existing = repository.findByCompanyIdAndSourceModuleAndSourceDocumentIdAndSourceEventTypeAndSourceVersion(
                companyId, source.module(), source.documentId(), source.eventType(), source.version());
        if (existing.isPresent()) {
            log.info("POSTING_REQUEST_ALREADY_QUEUED | company: {} | source: {} | id: {}",
                    companyId, source, existing.get().getId());
            return existing.get();
        }

        LocalDateTime now = LocalDateTime.now();
        PostingRequest request = new PostingRequest();
        request.setCompanyId(companyId);
        request.setSourceModule(source.module());
        request.setSourceDocumentId(source.documentId());
        request.setSourceEventType(source.eventType());
        request.setSourceVersion(source.version());
        request.setPayload(mapper.writeValueAsString(entry));
        request.setStatus(PostingRequestStatus.PENDING);
        request.setAttempts(0);
        request.setNextAttemptAt(now);
        request.setCreatedAt(now);
        request.setUpdatedAt(now);
        request.setCreatedBy(currentUserEmail());

        PostingRequest saved = repository.save(request);
        log.info("POSTING_REQUEST_QUEUED | company: {} | source: {} | id: {}", companyId, source, saved.getId());
        return saved;
    }

    private static String currentUserEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal p ? p.getUsername() : null;
    }
}
