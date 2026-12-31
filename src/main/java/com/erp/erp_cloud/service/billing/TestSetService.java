package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.dto.billing.SalesDraftRequest;
import com.erp.erp_cloud.dto.billing.TestSetDtos.DocumentRow;
import com.erp.erp_cloud.dto.billing.TestSetDtos.InvoiceRequest;
import com.erp.erp_cloud.dto.billing.TestSetDtos.Summary;
import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.DianSubmission;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingSettingsRepository;
import com.erp.erp_cloud.repository.DianSubmissionRepository;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * FE paso 5.5: assistant for the habilitacion test set of a company.
 *
 * - createAndSend: ONE test invoice per call (draft -> issue -> sign -> SendTestSetAsync). The screen calls it as many
 *   times as the DIAN portal asks for, so no request waits for many DIAN answers (Cloud Run timeout).
 * - refresh: asks the result of up to MAX_REFRESH sent documents per call.
 * - summary: the documents sent to the set, counted by state, and the last answer of the DIAN about the set.
 *
 * Each step uses the normal services (same numbering, signature and dian_submissions as any invoice). Test invoices
 * are habilitacion documents: they have no accounting effect.
 */
@Service
@RequiredArgsConstructor
public class TestSetService extends TenantAwareService {

    static final int MAX_REFRESH = 5;
    static final String DEFAULT_DESCRIPTION = "Servicio de prueba habilitacion DIAN";

    private final BillingSettingsRepository settingsRepository;
    private final SalesDocumentRepository documents;
    private final DianSubmissionRepository submissions;
    private final SalesDocumentService sales;
    private final DianBillingService billing;

    public Summary summary() {
        long companyId = currentTenantId();
        BillingSettings settings = settingsRepository.findById(companyId).orElse(null);
        boolean available = isAvailable(settings);

        List<DocumentRow> rows = new ArrayList<>();
        int accepted = 0;
        int rejected = 0;
        int inProcess = 0;
        int notSent = 0;
        DianSubmission setAnswer = null;
        List<Long> ids = new ArrayList<>(submissions.documentIdsWithOperation(companyId, DianOperation.SEND_TEST_SET));
        ids.sort(Comparator.reverseOrder());
        for (Long id : ids) {
            SalesDocument doc = documents.findByIdAndCompanyId(id, companyId).orElse(null);
            if (doc == null) continue;
            List<DianSubmission> subs = submissions.findByCompanyIdAndDocumentIdOrderByAttemptAsc(companyId, id);
            DianSubmission last = subs.isEmpty() ? null : subs.get(subs.size() - 1);
            for (DianSubmission s : subs) {
                if (isSetAnswer(s) && (setAnswer == null || s.getSentAt().isAfter(setAnswer.getSentAt()))) setAnswer = s;
            }
            switch (doc.getStatus()) {
                case ACCEPTED -> accepted++;
                case REJECTED -> rejected++;
                case SENT -> inProcess++;
                default -> notSent++;
            }
            rows.add(new DocumentRow(doc.getId(), number(doc), doc.getStatus(), doc.getPayableAmount(),
                    last == null ? null : last.getOutcome(), last == null ? null : last.getStatusMessage(),
                    last == null ? null : last.getErrorsText()));
        }
        String setMessage = setAnswer == null ? null : setAnswer.getStatusMessage();
        boolean setAccepted = setMessage != null && setMessage.toLowerCase(Locale.ROOT).contains("aceptado");
        return new Summary(available, settings == null ? null : settings.getTestSetId(), rows.size(), accepted,
                rejected, inProcess, notSent, setAccepted, setMessage, rows);
    }

    public DocumentRow createAndSend(InvoiceRequest req) {
        long companyId = currentTenantId();
        requireAvailable(companyId);
        if (req == null || req.customerId() == null) {
            throw new InvalidOperationException("Seleccione el cliente de prueba.", "TEST_SET_CUSTOMER_REQUIRED");
        }
        if (req.unitPrice() == null || req.unitPrice().signum() <= 0) {
            throw new InvalidOperationException("El valor de la factura de prueba debe ser mayor que cero.", "TEST_SET_PRICE_INVALID");
        }
        String description = req.description() == null || req.description().isBlank() ? DEFAULT_DESCRIPTION : req.description().trim();
        SalesDocument draft = sales.saveDraft(new SalesDraftRequest(null, SalesDocumentKind.FV, req.customerId(), "1", "10",
                null, "Set de pruebas de habilitacion DIAN", null, null,
                List.of(new SalesDraftRequest.Line(null, description, "94", BigDecimal.ONE, req.unitPrice(), BigDecimal.ZERO,
                        null, req.taxId() == null ? List.of() : List.of(req.taxId()))),
                List.of()));
        sales.issue(draft.getId(), "");
        billing.sign(draft.getId());
        DianSubmission sent = billing.send(draft.getId());
        SalesDocument doc = documents.findByIdAndCompanyId(draft.getId(), companyId).orElseThrow();
        return new DocumentRow(doc.getId(), number(doc), doc.getStatus(), doc.getPayableAmount(), sent.getOutcome(),
                sent.getStatusMessage(), sent.getErrorsText());
    }

    public Summary refresh(List<Long> documentIds) {
        long companyId = currentTenantId();
        requireAvailable(companyId);
        List<Long> ids = documentIds == null ? List.of() : documentIds;
        if (ids.size() > MAX_REFRESH) {
            throw new InvalidOperationException("Consulte maximo " + MAX_REFRESH + " documentos por vez.", "TEST_SET_REFRESH_TOO_MANY");
        }
        for (Long id : ids) {
            SalesDocument doc = documents.findByIdAndCompanyId(id, companyId).orElse(null);
            if (doc != null && doc.getStatus() == SalesDocumentStatus.SENT) {
                billing.refreshStatus(id);
            }
        }
        return summary();
    }

    // ------------------------------------------------------------------ helpers

    private void requireAvailable(long companyId) {
        BillingSettings settings = settingsRepository.findById(companyId).orElseThrow(() -> new InvalidOperationException(
                "La empresa no tiene configurada la facturacion electronica.", "BILLING_NOT_CONFIGURED"));
        if (!isAvailable(settings)) {
            throw new InvalidOperationException("El set de pruebas solo esta disponible en habilitacion con TestSetId.",
                    "TEST_SET_NOT_AVAILABLE");
        }
        if (!settings.isInvoicingEnabled()) {
            throw new InvalidOperationException("La facturacion electronica no esta activa para la empresa.", "BILLING_NOT_ENABLED");
        }
    }

    static boolean isAvailable(BillingSettings s) {
        return s != null && s.getEnvironment() == BillingEnvironment.HABILITACION
                && s.getTestSetId() != null && !s.getTestSetId().isBlank();
    }

    /** An answer of GetStatusZip about the set itself (the DIAN names the set in the message). */
    static boolean isSetAnswer(DianSubmission s) {
        return s.getOperation() == DianOperation.GET_STATUS && s.getStatusMessage() != null && s.getSentAt() != null
                && s.getStatusMessage().toLowerCase(Locale.ROOT).contains("set de prueba");
    }

    private static String number(SalesDocument d) {
        return d.getNumber() == null ? null : (d.getPrefix() == null ? "" : d.getPrefix()) + d.getNumber();
    }
}
