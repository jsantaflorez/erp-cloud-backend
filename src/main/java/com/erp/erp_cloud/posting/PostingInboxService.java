package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.audit.AuditAction;
import com.erp.erp_cloud.audit.AuditEntity;
import com.erp.erp_cloud.audit.AuditEvent;
import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.entity.JournalEntry;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.exception.ResourceNotFoundException;
import com.erp.erp_cloud.repository.JournalEntryRepository;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * C3 paso 3: the inbox of a company's posting requests -- what the modules
 * asked to post, what was posted, and what failed and why. A FAILED request
 * (closed period, inactive account...) is retried from here once the cause
 * is fixed: it goes back to PENDING and the relay takes it in its next run.
 */
@Service
public class PostingInboxService extends TenantAwareService {

    private static final int MAX_PAGE_SIZE = 200;

    private final PostingRequestRepository repository;
    private final JournalEntryRepository journalEntryRepository;
    private final ObjectMapper mapper;

    public PostingInboxService(PostingRequestRepository repository, JournalEntryRepository journalEntryRepository,
                               ObjectMapper mapper) {
        this.repository = repository;
        this.journalEntryRepository = journalEntryRepository;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PostingInboxPageDTO list(String status, int page, int size) {
        Long companyId = currentTenantId();
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, MAX_PAGE_SIZE)));
        Page<PostingRequest> result = status == null || status.isBlank()
                ? repository.findByCompanyIdOrderByIdDesc(companyId, pageable)
                : repository.findByCompanyIdAndStatusOrderByIdDesc(companyId, parseStatus(status), pageable);

        List<Long> entryIds = result.getContent().stream()
                .map(PostingRequest::getJournalEntryId).filter(Objects::nonNull).toList();
        Map<Long, String> numbers = entryIds.isEmpty() ? Map.of()
                : journalEntryRepository.findAllById(entryIds).stream()
                .filter(e -> companyId.equals(e.getCompany().getId()))
                .collect(Collectors.toMap(JournalEntry::getId, JournalEntry::getDocumentNumber));

        Map<String, Long> counts = new LinkedHashMap<>();
        for (PostingRequestStatus s : PostingRequestStatus.values()) {
            counts.put(s.name(), 0L);
        }
        for (Object[] row : repository.countByStatus(companyId)) {
            counts.put(((PostingRequestStatus) row[0]).name(), ((Number) row[1]).longValue());
        }

        List<PostingInboxItemDTO> items = result.getContent().stream()
                .map(r -> toItem(r, r.getJournalEntryId() == null ? null : numbers.get(r.getJournalEntryId())))
                .toList();
        return new PostingInboxPageDTO(items, result.getTotalElements(), pageable.getPageNumber(),
                pageable.getPageSize(), counts);
    }

    /** FAILED -> PENDING, due now. Only FAILED can be retried. */
    @Transactional
    public PostingInboxItemDTO retry(Long id) {
        Long companyId = currentTenantId();
        PostingRequest r = repository.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PostingRequest", id));
        if (r.getStatus() != PostingRequestStatus.FAILED) {
            throw new InvalidOperationException("Only a failed request can be retried.", "POSTING_REQUEST_NOT_FAILED");
        }
        String previousError = r.getLastErrorCode();
        LocalDateTime now = LocalDateTime.now();
        r.setStatus(PostingRequestStatus.PENDING);
        r.setNextAttemptAt(now);
        r.setUpdatedAt(now);
        repository.save(r);
        audit(AuditEvent.of(AuditAction.UPDATE, AuditEntity.POSTING_REQUEST, r.getId(),
                        r.getSourceModule() + " " + r.getSourceDocumentId())
                .withSummary("Reintento de contabilización (error anterior: " + previousError + ")"));
        return toItem(r, null);
    }

    private PostingInboxItemDTO toItem(PostingRequest r, String journalDocumentNumber) {
        JournalEntryRequest entry = readPayload(r.getPayload());
        BigDecimal amount = null;
        int lines = 0;
        if (entry != null && entry.getItems() != null) {
            lines = entry.getItems().size();
            amount = entry.getItems().stream()
                    .map(i -> i.getDebit() == null ? BigDecimal.ZERO : i.getDebit())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        return new PostingInboxItemDTO(r.getId(), r.getSourceModule(), r.getSourceDocumentId(),
                r.getSourceEventType(), r.getSourceVersion(), r.getStatus().name(), r.getAttempts(),
                r.getNextAttemptAt(), r.getLastErrorCode(), r.getLastErrorMessage(), r.getJournalEntryId(),
                journalDocumentNumber, entry == null ? null : entry.getEntryDate(),
                entry == null ? null : entry.getDescription(), amount, lines, r.getCreatedAt(),
                r.getCreatedBy(), r.getPostedAt());
    }

    private JournalEntryRequest readPayload(String payload) {
        try {
            return mapper.readValue(payload, JournalEntryRequest.class);
        } catch (JacksonException ex) {
            return null;
        }
    }

    private static PostingRequestStatus parseStatus(String status) {
        try {
            return PostingRequestStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new InvalidOperationException("Unknown status: " + status, "INVALID_POSTING_STATUS");
        }
    }
}
