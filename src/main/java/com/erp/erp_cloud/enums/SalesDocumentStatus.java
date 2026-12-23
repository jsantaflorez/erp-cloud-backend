package com.erp.erp_cloud.enums;

/** FE (V30): life cycle of a sales document. Only DRAFT can be edited; ISSUED and later are immutable (corrected with a credit/debit note). */
public enum SalesDocumentStatus { DRAFT, ISSUED, SENT, ACCEPTED, REJECTED, CONTINGENCY }
