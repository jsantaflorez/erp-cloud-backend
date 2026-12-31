package com.erp.erp_cloud.dto.billing;

import com.erp.erp_cloud.enums.DianOutcome;
import com.erp.erp_cloud.enums.SalesDocumentStatus;

import java.math.BigDecimal;
import java.util.List;

/** FE paso 5.5: habilitacion test set assistant. */
public final class TestSetDtos {

    private TestSetDtos() {
    }

    /** One test invoice: customer, optional tax (e.g. IVA 19), description and unit price (quantity 1). */
    public record InvoiceRequest(Long customerId, Long taxId, String description, BigDecimal unitPrice) {}

    /** Documents to ask the DIAN about (at most TestSetService.MAX_REFRESH per call). */
    public record RefreshRequest(List<Long> documentIds) {}

    public record DocumentRow(Long id, String number, SalesDocumentStatus status, BigDecimal payableAmount,
                              DianOutcome lastOutcome, String lastMessage, String errors) {}

    /**
     * available = habilitacion with a TestSetId. setMessage = last answer of the DIAN about the set itself
     * ("Set de prueba ... se encuentra Aceptado"); setAccepted when it says Aceptado.
     */
    public record Summary(boolean available, String testSetId, int total, int accepted, int rejected, int inProcess,
                          int notSent, boolean setAccepted, String setMessage, List<DocumentRow> documents) {}
}
