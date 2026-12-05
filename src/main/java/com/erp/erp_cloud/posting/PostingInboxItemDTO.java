package com.erp.erp_cloud.posting;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * C3: one row of the inbox ("Pendientes por contabilizar"). The entry
 * date, description, amount and lines come from the queued payload, so the
 * user sees what the module wanted to post even when it failed.
 */
public record PostingInboxItemDTO(
        Long id,
        String sourceModule,
        String sourceDocumentId,
        String sourceEventType,
        Integer sourceVersion,
        String status,
        int attempts,
        LocalDateTime nextAttemptAt,
        String lastErrorCode,
        String lastErrorMessage,
        Long journalEntryId,
        String journalDocumentNumber,
        LocalDate entryDate,
        String description,
        BigDecimal amount,
        int lines,
        LocalDateTime createdAt,
        String createdBy,
        LocalDateTime postedAt) {
}
