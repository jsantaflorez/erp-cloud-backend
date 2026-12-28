package com.erp.erp_cloud.enums;

/**
 * FE (V31): result of one attempt. TRANSPORT_ERROR = no answer (resend the same XML after asking the status);
 * SERVICE_ERROR = the web service refused the request (fault, HTTP error), not a validation of the document.
 */
public enum DianOutcome { ACCEPTED, REJECTED, IN_PROCESS, TRANSPORT_ERROR, SERVICE_ERROR }
