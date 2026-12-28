package com.erp.erp_cloud.service.billing.storage;

/** FE: a billing file could not be stored or read. Messages carry the path only, never the content. */
public class BillingStorageException extends RuntimeException {

    private final boolean notFound;

    public BillingStorageException(String message, boolean notFound, Throwable cause) {
        super(message, cause);
        this.notFound = notFound;
    }

    public boolean isNotFound() {
        return notFound;
    }
}
