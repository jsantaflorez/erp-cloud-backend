package com.erp.erp_cloud.service.billing.dian;

/**
 * FE paso 5.3: the DIAN web service could not be used (network, timeout, HTTP error or SOAP fault). It says nothing
 * about the document itself: the caller keeps the same signed XML and retries after asking the status (design 5.1,
 * idempotent resend). {@code transport} = no answer at all (network/timeout).
 */
public class DianServiceException extends RuntimeException {

    private final boolean transport;
    private final int httpStatus;

    public DianServiceException(String message, boolean transport, int httpStatus, Throwable cause) {
        super(message, cause);
        this.transport = transport;
        this.httpStatus = httpStatus;
    }

    public boolean isTransport() {
        return transport;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
