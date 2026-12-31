package com.erp.erp_cloud.dto.billing;

import com.erp.erp_cloud.entity.DianSubmission;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.DianOutcome;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** FE paso 5.4 D2: what the API returns for sales documents and their DIAN attempts (no storage paths, no secrets). */
public final class SalesDocumentViews {

    /** A line with its taxes, e.g. to start a credit/debit note from the invoice. */
    public record LineView(Integer lineNo, Long productId, String description, String unitCode, BigDecimal quantity,
                           BigDecimal unitPrice, BigDecimal discountAmount, BigDecimal lineExtensionAmount,
                           java.util.List<Long> taxIds) {}

    private SalesDocumentViews() {}

    public record DocumentView(Long id, SalesDocumentKind kind, SalesDocumentStatus status, String prefix, Long number,
                               LocalDateTime issueAt, LocalDate dueDate, Long customerId, String paymentForm,
                               String currency, String notes, BigDecimal lineExtensionAmount, BigDecimal taxTotal,
                               BigDecimal payableAmount, String cufeCude, String xmlFileName, boolean signed,
                               LocalDateTime dianValidatedAt, Integer version, Long referencedDocumentId,
                               String correctionConceptCode) {

        public static DocumentView of(SalesDocument d) {
            return new DocumentView(d.getId(), d.getKind(), d.getStatus(), d.getPrefix(), d.getNumber(), d.getIssueAt(),
                    d.getDueDate(), d.getCustomerId(), d.getPaymentForm(), d.getCurrency(), d.getNotes(),
                    d.getLineExtensionAmount(), d.getTaxTotal(), d.getPayableAmount(), d.getCufeCude(),
                    d.getXmlFileName(), d.getSignedXmlObject() != null, d.getDianValidatedAt(), d.getVersion(),
                    d.getReferencedDocumentId(), d.getCorrectionConceptCode());
        }
    }

    public record SubmissionView(Integer attempt, DianOperation operation, BillingEnvironment environment,
                                 LocalDateTime sentAt, Integer durationMs, DianOutcome outcome, String statusCode,
                                 String statusMessage, String errors, String trackId) {

        public static SubmissionView of(DianSubmission s) {
            return new SubmissionView(s.getAttempt(), s.getOperation(), s.getEnvironment(), s.getSentAt(),
                    s.getDurationMs(), s.getOutcome(), s.getStatusCode(), s.getStatusMessage(), s.getErrorsText(),
                    s.getTrackId());
        }
    }
}
