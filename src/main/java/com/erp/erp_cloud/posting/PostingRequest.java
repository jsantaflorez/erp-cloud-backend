package com.erp.erp_cloud.posting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * C3 (auditoría F2-06 / F1-16): a module asks for a journal entry to be
 * posted. Saved in the module's own transaction (outbox); the relay posts
 * it later through LedgerPostingService. See V19__posting_requests.sql.
 *
 * Plain ids instead of @ManyToOne on purpose, like JournalEntryHistory: the
 * relay works company by company and never loads the request together with
 * the company or the entry.
 */
@Entity
@Table(name = "posting_requests")
@Getter
@Setter
public class PostingRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false)
    private Long companyId;

    @Column(name = "source_module", nullable = false, length = 30)
    private String sourceModule;

    @Column(name = "source_document_id", nullable = false, length = 64)
    private String sourceDocumentId;

    @Column(name = "source_event_type", nullable = false, length = 40)
    private String sourceEventType;

    @Column(name = "source_version", nullable = false)
    private Integer sourceVersion;

    /** JournalEntryRequest of the entry to post, as JSON. */
    @Column(name = "payload", nullable = false, columnDefinition = "LONGTEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private PostingRequestStatus status = PostingRequestStatus.PENDING;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    @Column(name = "last_error_code", length = 80)
    private String lastErrorCode;

    @Column(name = "last_error_message", length = 500)
    private String lastErrorMessage;

    @Column(name = "journal_entry_id")
    private Long journalEntryId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    /** Who created the module document (e-mail), for the inbox. */
    @Column(name = "created_by", length = 150, updatable = false)
    private String createdBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "posted_at")
    private LocalDateTime postedAt;

    public PostingSource source() {
        return new PostingSource(sourceModule, sourceDocumentId, sourceEventType, sourceVersion);
    }
}
