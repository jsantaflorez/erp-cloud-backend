package com.erp.erp_cloud.dto.billing;

import com.erp.erp_cloud.enums.SalesDocumentKind;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * FE paso 4: create or replace a DRAFT sales document. The company always comes from the
 * session, never from the request. Lines are replaced as a whole on every save.
 */
public record SalesDraftRequest(
        Long id,
        SalesDocumentKind kind,
        Long customerId,
        String paymentForm,
        String paymentMeansCode,
        LocalDate dueDate,
        String notes,
        Long referencedDocumentId,
        String correctionConceptCode,
        List<Line> lines,
        List<Withholding> withholdings) {

    public record Line(Long productId, String description, String unitCode, BigDecimal quantity,
                       BigDecimal unitPrice, BigDecimal discountAmount, Long revenueAccountId, List<Long> taxIds) {}

    public record Withholding(Long taxId, BigDecimal taxableAmount) {}
}
