package com.erp.erp_cloud.posting;

/** C3: life of a posting request (see V19__posting_requests.sql). */
public enum PostingRequestStatus {
    /** Waiting for the relay. */
    PENDING,
    /** The journal entry was posted (journalEntryId is set). */
    POSTED,
    /** Needs a correction (closed period, inactive account...); retried from the inbox. */
    FAILED,
    /** Dropped on purpose (the module cancelled the document). */
    CANCELLED
}
