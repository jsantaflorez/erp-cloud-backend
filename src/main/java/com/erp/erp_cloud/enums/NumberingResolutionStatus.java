package com.erp.erp_cloud.enums;

/** FE (V29): numbering resolution life cycle. Only one ACTIVE per company + kind + prefix; the next one is prepared as PENDING. */
public enum NumberingResolutionStatus { PENDING, ACTIVE, EXHAUSTED, EXPIRED, INACTIVE }
