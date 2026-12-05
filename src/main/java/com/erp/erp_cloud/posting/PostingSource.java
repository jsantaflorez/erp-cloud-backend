package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.exception.InvalidOperationException;

/**
 * C3: which event of which module document a journal entry comes from.
 * The same four values end up in the posted entry (journal_entries
 * source_* columns, V16), so the pair request/entry is unique per company.
 *
 * @param module     e.g. "BILLING", "TREASURY", "PAYROLL"
 * @param documentId id of the document in its module (e.g. "FV-1024")
 * @param eventType  e.g. "INVOICE_ISSUED", "CREDIT_NOTE"
 * @param version    1 for the first posting; a new version after the
 *                   module corrects the document and must post again
 */
public record PostingSource(String module, String documentId, String eventType, int version) {

    public PostingSource {
        module = required(module, 30, "module");
        documentId = required(documentId, 64, "documentId");
        eventType = required(eventType, 40, "eventType");
        if (version < 1) {
            throw new InvalidOperationException("Posting source version must be 1 or more.", "INVALID_POSTING_SOURCE");
        }
    }

    public static PostingSource of(String module, String documentId, String eventType) {
        return new PostingSource(module, documentId, eventType, 1);
    }

    private static String required(String value, int max, String field) {
        if (value == null || value.isBlank()) {
            throw new InvalidOperationException("Posting source " + field + " is required.", "INVALID_POSTING_SOURCE");
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new InvalidOperationException(
                    "Posting source " + field + " is longer than " + max + ".", "INVALID_POSTING_SOURCE");
        }
        return trimmed;
    }
}
