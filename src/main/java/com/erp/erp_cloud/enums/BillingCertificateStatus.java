package com.erp.erp_cloud.enums;

/** FE (V29): signing certificate life cycle. Only one ACTIVE per company; a new one waits as PENDING so rotation never leaves a gap. */
public enum BillingCertificateStatus { PENDING, ACTIVE, RETIRED }
