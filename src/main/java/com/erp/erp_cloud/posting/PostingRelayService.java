package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.dto.JournalEntryRequest;
import com.erp.erp_cloud.dto.JournalEntryResponseDTO;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.exception.BusinessException;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.PostingRequestRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.JournalEntryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * C3 (auditoría F2-06 / F1-16): the relay. Takes the due requests of
 * posting_requests and posts each one through JournalEntryService
 * .createFromModule() -> LedgerPostingService, company by company.
 *
 * Each request is posted in its own transaction, together with marking it
 * POSTED: either both happen or neither. Outcome of a failure:
 *  - a business rule (closed period, inactive account, wrong document type,
 *    unbalanced...) -> FAILED with the reason; it waits in the inbox until
 *    someone corrects it and retries. Retrying blindly would fail the same way.
 *  - anything else (database busy, a bug) -> back to PENDING with a growing
 *    wait (1, 5, 15, 60 min); after MAX_ATTEMPTS it becomes FAILED too.
 * A retry can never post twice: createFromModule() is idempotent by source
 * and uk_je_source backs it up in the database.
 *
 * Runs without a user: the entries and the audit log show no user (system).
 */
@Service
public class PostingRelayService {

    private static final Logger log = LoggerFactory.getLogger(PostingRelayService.class);

    static final int MAX_ATTEMPTS = 5;
    private static final Duration[] BACKOFF = {
            Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(60)};

    /** What one run did. */
    public record RelayResult(int taken, int posted, int failed, int retrying) {
    }

    enum Outcome { POSTED, FAILED, RETRY }

    private final PostingQueue queue;
    private final PostingRequestRepository repository;
    private final CompanyRepository companyRepository;
    private final JournalEntryService journalEntryService;
    private final ObjectMapper mapper;
    private final TransactionOperations tx;

    @Autowired
    public PostingRelayService(PostingQueue queue, PostingRequestRepository repository,
                               CompanyRepository companyRepository, JournalEntryService journalEntryService,
                               ObjectMapper mapper, PlatformTransactionManager txManager) {
        this(queue, repository, companyRepository, journalEntryService, mapper, new TransactionTemplate(txManager));
    }

    PostingRelayService(PostingQueue queue, PostingRequestRepository repository,
                        CompanyRepository companyRepository, JournalEntryService journalEntryService,
                        ObjectMapper mapper, TransactionOperations tx) {
        this.queue = queue;
        this.repository = repository;
        this.companyRepository = companyRepository;
        this.journalEntryService = journalEntryService;
        this.mapper = mapper;
        this.tx = tx;
    }

    /** Takes up to {@code batchSize} due requests and posts them. */
    public RelayResult runOnce(int batchSize) {
        List<Long> ids = tx.execute(status -> queue.claimDue(Math.max(1, batchSize)));
        int posted = 0;
        int failed = 0;
        int retrying = 0;
        for (Long id : ids == null ? List.<Long>of() : ids) {
            switch (process(id)) {
                case POSTED -> posted++;
                case FAILED -> failed++;
                case RETRY -> retrying++;
            }
        }
        RelayResult result = new RelayResult(ids == null ? 0 : ids.size(), posted, failed, retrying);
        if (result.taken() > 0) {
            log.info("POSTING_RELAY_RUN | {}", result);
        }
        return result;
    }

    Outcome process(Long id) {
        PostingRequest request = repository.findById(id).orElse(null);
        if (request == null || request.getStatus() != PostingRequestStatus.PENDING) {
            return Outcome.RETRY; // taken by someone else or changed meanwhile: nothing to do now
        }
        try {
            Company company = companyRepository.findById(request.getCompanyId())
                    .orElseThrow(() -> new InvalidOperationException("Company not found.", "COMPANY_NOT_FOUND"));
            TenantContext.setContext(company);

            JournalEntryRequest entry = readPayload(request);
            PostingSource source = request.source();
            tx.executeWithoutResult(status -> {
                JournalEntryResponseDTO posted = journalEntryService.createFromModule(entry, source);
                markPosted(id, posted.getId());
            });
            log.info("POSTING_REQUEST_POSTED | id: {} | company: {} | source: {}", id, request.getCompanyId(), source);
            return Outcome.POSTED;
        } catch (BusinessException ex) {
            markFailed(id, ex.getErrorCode() != null ? ex.getErrorCode() : "BUSINESS_RULE", ex.getMessage());
            log.warn("POSTING_REQUEST_FAILED | id: {} | code: {} | {}", id, ex.getErrorCode(), ex.getMessage());
            return Outcome.FAILED;
        } catch (DataIntegrityViolationException ex) {
            // Most likely another run posted the same source at the same moment:
            // the next attempt finds that entry and marks the request POSTED.
            return scheduleRetry(id, "DATA_INTEGRITY", ex.getMostSpecificCause().getMessage());
        } catch (RuntimeException ex) {
            log.error("POSTING_REQUEST_ERROR | id: {} | {}", id, ex.toString(), ex);
            return scheduleRetry(id, "UNEXPECTED_ERROR", ex.toString());
        } finally {
            TenantContext.clear();
        }
    }

    private JournalEntryRequest readPayload(PostingRequest request) {
        try {
            return mapper.readValue(request.getPayload(), JournalEntryRequest.class);
        } catch (JacksonException ex) {
            throw new InvalidOperationException("The queued entry could not be read.", "INVALID_POSTING_PAYLOAD");
        }
    }

    private void markPosted(Long id, Long journalEntryId) {
        PostingRequest r = repository.findById(id).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        r.setStatus(PostingRequestStatus.POSTED);
        r.setJournalEntryId(journalEntryId);
        r.setAttempts(r.getAttempts() + 1);
        r.setLastErrorCode(null);
        r.setLastErrorMessage(null);
        r.setPostedAt(now);
        r.setUpdatedAt(now);
        repository.save(r);
    }

    private void markFailed(Long id, String code, String message) {
        tx.executeWithoutResult(status -> repository.findById(id).ifPresent(r -> {
            r.setStatus(PostingRequestStatus.FAILED);
            r.setAttempts(r.getAttempts() + 1);
            r.setLastErrorCode(cut(code, 80));
            r.setLastErrorMessage(cut(message, 500));
            r.setUpdatedAt(LocalDateTime.now());
            repository.save(r);
        }));
    }

    private Outcome scheduleRetry(Long id, String code, String message) {
        Outcome[] outcome = {Outcome.RETRY};
        tx.executeWithoutResult(status -> repository.findById(id).ifPresent(r -> {
            int attempts = r.getAttempts() + 1;
            LocalDateTime now = LocalDateTime.now();
            r.setAttempts(attempts);
            r.setLastErrorCode(cut(code, 80));
            r.setLastErrorMessage(cut(message, 500));
            r.setUpdatedAt(now);
            if (attempts >= MAX_ATTEMPTS) {
                r.setStatus(PostingRequestStatus.FAILED);
                outcome[0] = Outcome.FAILED;
            } else {
                r.setNextAttemptAt(now.plus(BACKOFF[Math.min(attempts - 1, BACKOFF.length - 1)]));
            }
            repository.save(r);
        }));
        return outcome[0];
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
