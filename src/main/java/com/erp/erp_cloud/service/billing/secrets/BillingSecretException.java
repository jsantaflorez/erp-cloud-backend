package com.erp.erp_cloud.service.billing.secrets;

/** FE paso 5.3 B: a secret could not be read or written. Messages carry the secret NAME only, never its value. */
public class BillingSecretException extends RuntimeException {

    private final boolean notFound;

    public BillingSecretException(String message, boolean notFound, Throwable cause) {
        super(message, cause);
        this.notFound = notFound;
    }

    public boolean isNotFound() {
        return notFound;
    }
}
