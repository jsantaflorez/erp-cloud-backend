package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.dto.billing.SalesDraftRequest;
import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.entity.Product;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.entity.SalesDocumentLine;
import com.erp.erp_cloud.entity.SalesDocumentLineTax;
import com.erp.erp_cloud.entity.SalesDocumentWithholding;
import com.erp.erp_cloud.entity.Tax;
import com.erp.erp_cloud.entity.TaxRate;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.enums.TaxCategory;
import com.erp.erp_cloud.enums.WithholdingType;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.ChartOfAccountsRepository;
import com.erp.erp_cloud.repository.ProductRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineRepository;
import com.erp.erp_cloud.repository.SalesDocumentLineTaxRepository;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.repository.SalesDocumentWithholdingRepository;
import com.erp.erp_cloud.repository.TaxRateRepository;
import com.erp.erp_cloud.repository.TaxRepository;
import com.erp.erp_cloud.repository.ThirdPartyRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * FE paso 4: drafts and issue of sales documents, still without the DIAN.
 *
 * - saveDraft: creates or replaces a DRAFT (lines replaced as a whole), with the
 *   rate of each tax valid on the day and the totals from SalesDocumentCalculator.
 * - issue: validates the draft, takes the number with NumberingService (lock on the
 *   active resolution, same transaction) and freezes the document as ISSUED.
 *   An issued document is never edited again: it is corrected with a credit/debit note.
 *
 * The company always comes from the session. Not exposed through an endpoint yet:
 * issuing only makes sense once the DIAN channel exists (plan, step 5).
 */
@Service
@RequiredArgsConstructor
public class SalesDocumentService extends TenantAwareService {

    static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final SalesDocumentRepository documents;
    private final SalesDocumentLineRepository lines;
    private final SalesDocumentLineTaxRepository lineTaxes;
    private final SalesDocumentWithholdingRepository withholdings;
    private final ThirdPartyRepository thirdParties;
    private final ProductRepository products;
    private final TaxRepository taxes;
    private final TaxRateRepository taxRates;
    private final ChartOfAccountsRepository accounts;
    private final NumberingService numbering;

    @Transactional
    public SalesDocument saveDraft(SalesDraftRequest req) {
        Long companyId = currentTenantId();
        LocalDate today = LocalDate.now(BOGOTA);
        SalesDocument doc = req.id() == null ? new SalesDocument() : documents.findByIdAndCompanyId(req.id(), companyId)
                .orElseThrow(() -> fail("Documento no encontrado.", "SALES_DOCUMENT_NOT_FOUND"));
        if (doc.getStatus() != SalesDocumentStatus.DRAFT) {
            throw fail("Solo se puede modificar un documento en borrador.", "SALES_DOCUMENT_NOT_DRAFT");
        }
        if (req.kind() == null || req.kind() == SalesDocumentKind.DS) {
            throw fail("Tipo de documento no valido (FV, NC o ND).", "SALES_DOCUMENT_KIND_INVALID");
        }
        thirdParties.findById(req.customerId())
                .filter(tp -> companyId.equals(tp.getCompany().getId()))
                .orElseThrow(() -> fail("El cliente no existe en esta empresa.", "SALES_CUSTOMER_NOT_FOUND"));
        String paymentForm = req.paymentForm() == null ? "1" : req.paymentForm();
        if ("2".equals(paymentForm) && req.dueDate() == null) {
            throw fail("Una venta a credito exige fecha de vencimiento.", "SALES_DUE_DATE_REQUIRED");
        }
        if (req.kind() == SalesDocumentKind.FV && req.referencedDocumentId() != null) {
            throw fail("Una factura no referencia otro documento.", "SALES_REFERENCE_NOT_ALLOWED");
        }
        if (req.referencedDocumentId() != null) {
            SalesDocument ref = documents.findByIdAndCompanyId(req.referencedDocumentId(), companyId)
                    .orElseThrow(() -> fail("El documento referenciado no existe en esta empresa.", "SALES_REFERENCE_NOT_FOUND"));
            if (ref.getStatus() == SalesDocumentStatus.DRAFT || ref.getKind() != SalesDocumentKind.FV) {
                throw fail("Una nota solo puede referenciar una factura emitida.", "SALES_REFERENCE_INVALID");
            }
        }
        if (req.lines() == null || req.lines().isEmpty()) {
            throw fail("El documento debe tener al menos una linea.", "SALES_NO_LINES");
        }

        // Resolve lines: product defaults, taxes with the rate valid today.
        List<SalesDocumentCalculator.LineInput> inputs = new ArrayList<>();
        List<SalesDocumentLine> newLines = new ArrayList<>();
        int no = 1;
        for (SalesDraftRequest.Line l : req.lines()) {
            Product product = l.productId() == null ? null : products.findByIdAndCompanyId(l.productId(), companyId)
                    .orElseThrow(() -> fail("Producto no encontrado en esta empresa.", "SALES_PRODUCT_NOT_FOUND"));
            if (l.quantity() == null || l.quantity().signum() <= 0) {
                throw fail("La cantidad de la linea " + no + " debe ser mayor que cero.", "SALES_LINE_QUANTITY_INVALID");
            }
            if (l.unitPrice() == null || l.unitPrice().signum() < 0) {
                throw fail("El precio de la linea " + no + " no es valido.", "SALES_LINE_PRICE_INVALID");
            }
            List<Long> taxIds = l.taxIds() != null ? l.taxIds()
                    : (product != null && product.getDefaultTaxId() != null ? List.of(product.getDefaultTaxId()) : List.of());
            List<SalesDocumentCalculator.TaxInput> lineTaxInputs = new ArrayList<>();
            for (Long taxId : taxIds) {
                Tax tax = tax(taxId, companyId);
                if (tax.getCategory() == TaxCategory.RETENCION) {
                    throw fail("Las retenciones no van en las lineas; registrelas como retencion informativa.", "SALES_TAX_NOT_ALLOWED");
                }
                lineTaxInputs.add(new SalesDocumentCalculator.TaxInput(tax.getId(), dianCode(tax), rateOn(tax, today)));
            }
            inputs.add(new SalesDocumentCalculator.LineInput(l.quantity(), l.unitPrice(), l.discountAmount(), lineTaxInputs));

            SalesDocumentLine line = new SalesDocumentLine();
            line.setCompanyId(companyId);
            line.setLineNo(no++);
            line.setProductId(product == null ? null : product.getId());
            String description = l.description() != null && !l.description().isBlank() ? l.description()
                    : (product != null ? product.getName() : null);
            if (description == null) {
                throw fail("Cada linea necesita una descripcion o un producto.", "SALES_LINE_DESCRIPTION_REQUIRED");
            }
            line.setDescription(description);
            line.setUnitCode(l.unitCode() != null ? l.unitCode() : (product != null ? product.getUnitCode() : "94"));
            line.setQuantity(l.quantity());
            line.setUnitPrice(l.unitPrice());
            line.setDiscountAmount(l.discountAmount() == null ? BigDecimal.ZERO : l.discountAmount());
            Long accountId = l.revenueAccountId() != null ? l.revenueAccountId() : (product != null ? product.getRevenueAccountId() : null);
            if (accountId != null) {
                ChartOfAccounts acc = accounts.findById(accountId)
                        .filter(a -> companyId.equals(a.getCompany().getId()) && a.isActive() && a.isPostingAccount())
                        .orElseThrow(() -> fail("La cuenta de ingreso debe ser de movimiento, activa y de esta empresa.", "SALES_ACCOUNT_INVALID"));
                line.setRevenueAccountId(acc.getId());
            }
            newLines.add(line);
        }

        SalesDocumentCalculator.Result calc;
        try {
            calc = SalesDocumentCalculator.calculate(inputs);
        } catch (IllegalArgumentException e) {
            throw fail(e.getMessage() + ".", "SALES_LINE_DISCOUNT_INVALID");
        }
        if (calc.payableAmount().signum() <= 0) {
            throw fail("El total del documento debe ser mayor que cero.", "SALES_TOTAL_NOT_POSITIVE");
        }

        // Header + totals.
        doc.setCompanyId(companyId);
        doc.setKind(req.kind());
        doc.setCustomerId(req.customerId());
        doc.setPaymentForm(paymentForm);
        doc.setPaymentMeansCode(req.paymentMeansCode() == null ? "10" : req.paymentMeansCode());
        doc.setDueDate(req.dueDate());
        doc.setNotes(req.notes());
        doc.setReferencedDocumentId(req.referencedDocumentId());
        doc.setCorrectionConceptCode(req.correctionConceptCode());
        doc.setLineExtensionAmount(calc.lineExtensionAmount());
        doc.setTaxExclusiveAmount(calc.taxExclusiveAmount());
        doc.setTaxTotal(calc.taxTotal());
        doc.setAllowanceTotal(calc.allowanceTotal());
        doc.setChargeTotal(calc.chargeTotal());
        doc.setPayableAmount(calc.payableAmount());
        doc = documents.saveAndFlush(doc);

        // Replace lines, their taxes (ON DELETE CASCADE) and the withholdings.
        lines.deleteAllInBatch(lines.findByCompanyIdAndDocumentIdOrderByLineNoAsc(companyId, doc.getId()));
        withholdings.deleteAllInBatch(withholdings.findByCompanyIdAndDocumentId(companyId, doc.getId()));
        for (int i = 0; i < newLines.size(); i++) {
            SalesDocumentLine line = newLines.get(i);
            SalesDocumentCalculator.LineResult r = calc.lines().get(i);
            line.setDocumentId(doc.getId());
            line.setLineExtensionAmount(r.lineExtensionAmount());
            line = lines.save(line);
            for (SalesDocumentCalculator.TaxResult t : r.taxes()) {
                SalesDocumentLineTax lt = new SalesDocumentLineTax();
                lt.setCompanyId(companyId);
                lt.setLineId(line.getId());
                lt.setTaxId(t.taxId());
                lt.setDianTaxCode(t.dianTaxCode());
                lt.setRate(t.ratePercent());
                lt.setTaxableAmount(t.taxableAmount());
                lt.setTaxAmount(t.taxAmount());
                lineTaxes.save(lt);
            }
        }
        for (SalesDraftRequest.Withholding w : req.withholdings() == null ? List.<SalesDraftRequest.Withholding>of() : req.withholdings()) {
            Tax tax = tax(w.taxId(), companyId);
            if (tax.getCategory() != TaxCategory.RETENCION) {
                throw fail("Solo un impuesto de categoria Retencion puede ir como retencion.", "SALES_WITHHOLDING_INVALID");
            }
            BigDecimal base = w.taxableAmount() == null ? calc.lineExtensionAmount() : w.taxableAmount().setScale(2, RoundingMode.HALF_UP);
            BigDecimal rate = rateOn(tax, today);
            SalesDocumentWithholding sw = new SalesDocumentWithholding();
            sw.setCompanyId(companyId);
            sw.setDocumentId(doc.getId());
            sw.setTaxId(tax.getId());
            sw.setDianTaxCode(dianCode(tax));
            sw.setWithholdingType(withholdingType(dianCode(tax)));
            sw.setTaxableAmount(base);
            sw.setRate(rate);
            sw.setAmount(base.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP));
            withholdings.save(sw);
        }
        return doc;
    }

    /**
     * DRAFT -> ISSUED: takes the next number of the active resolution (same transaction,
     * row lock) and freezes the document. @Version on SalesDocument rejects a concurrent edit.
     */
    @Transactional
    public SalesDocument issue(Long documentId, String prefix) {
        Long companyId = currentTenantId();
        SalesDocument doc = documents.findByIdAndCompanyId(documentId, companyId)
                .orElseThrow(() -> fail("Documento no encontrado.", "SALES_DOCUMENT_NOT_FOUND"));
        if (doc.getStatus() != SalesDocumentStatus.DRAFT) {
            throw fail("El documento ya fue emitido.", "SALES_DOCUMENT_NOT_DRAFT");
        }
        if (lines.findByCompanyIdAndDocumentIdOrderByLineNoAsc(companyId, documentId).isEmpty()) {
            throw fail("El documento debe tener al menos una linea.", "SALES_NO_LINES");
        }
        if (doc.getPayableAmount() == null || doc.getPayableAmount().signum() <= 0) {
            throw fail("El total del documento debe ser mayor que cero.", "SALES_TOTAL_NOT_POSITIVE");
        }
        LocalDateTime now = LocalDateTime.now(BOGOTA);
        NumberingService.Assignment a = numbering.assignNext(companyId, doc.getKind(), prefix, now.toLocalDate());
        doc.setResolutionId(a.resolutionId());
        doc.setPrefix(a.prefix());
        doc.setNumber(a.number());
        doc.setIssueAt(now);
        doc.setStatus(SalesDocumentStatus.ISSUED);
        return documents.saveAndFlush(doc);
    }

    private Tax tax(Long taxId, Long companyId) {
        Tax tax = taxes.findById(taxId)
                .filter(t -> companyId.equals(t.getCompany().getId()))
                .orElseThrow(() -> fail("Impuesto no encontrado en esta empresa.", "SALES_TAX_NOT_FOUND"));
        if (!tax.isActive()) {
            throw fail("El impuesto " + tax.getCode() + " esta inactivo.", "SALES_TAX_INACTIVE");
        }
        return tax;
    }

    private static String dianCode(Tax tax) {
        if (tax.getDianTaxCode() == null || tax.getDianTaxCode().isBlank()) {
            throw fail("El impuesto " + tax.getCode() + " no tiene codigo de tributo DIAN.", "SALES_TAX_WITHOUT_DIAN_CODE");
        }
        return tax.getDianTaxCode();
    }

    /** Rate (percent) valid on the day, from the tax's rate history (V21); the tax's own rate if no version applies. */
    BigDecimal rateOn(Tax tax, LocalDate day) {
        for (TaxRate r : taxRates.findByCompanyIdAndTaxIdOrderByValidFromDesc(tax.getCompany().getId(), tax.getId())) {
            if (!r.getValidFrom().isAfter(day) && (r.getValidTo() == null || !r.getValidTo().isBefore(day))) {
                return r.getRate();
            }
        }
        return tax.getRate();
    }

    private static WithholdingType withholdingType(String dianCode) {
        return switch (dianCode) {
            case "05" -> WithholdingType.RETEIVA;
            case "07" -> WithholdingType.RETEICA;
            default -> WithholdingType.RETEFUENTE;
        };
    }

    private static InvalidOperationException fail(String message, String code) {
        return new InvalidOperationException(message, code);
    }
}
