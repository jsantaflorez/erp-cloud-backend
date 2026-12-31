package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.entity.SalesDocumentLine;
import com.erp.erp_cloud.entity.SalesDocumentLineTax;
import com.erp.erp_cloud.entity.ThirdParty;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.service.billing.dian.DianInvoiceData;
import com.erp.erp_cloud.service.billing.dian.DianInvoiceXmlBuilder;
import com.erp.erp_cloud.service.billing.dian.DianLocations;
import com.erp.erp_cloud.service.billing.dian.NitVerificationDigit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * FE paso 5.4: turns an ISSUED sales invoice and its already-loaded company, settings, resolution and customer into
 * {@link DianInvoiceData}. Pure (no repositories): the caller loads everything of the current company. Any missing
 * data needed by the DIAN stops here with a clear message, before anything is signed or sent.
 */
public final class DianInvoiceMapper {

    /** Names of the tributos in the annex (table 13.2.2) for the most common codes. */
    private static final Map<String, String> TAX_NAMES = Map.of(
            "01", "IVA", "02", "IC", "03", "ICA", "04", "INC", "08", "IC Porcentual",
            "22", "INC Bolsas", "23", "INCarbono", "24", "INCombustibles", "34", "IBUA", "35", "ICUI");

    private DianInvoiceMapper() {}

    public record Source(SalesDocument document, List<SalesDocumentLine> lines,
                         Map<Long, List<SalesDocumentLineTax>> taxesByLine, Map<Long, String> productCodes,
                         Company company, BillingSettings settings, NumberingResolution resolution,
                         ThirdParty customer, List<String> customerTaxLevelCodes,
                         String softwarePin, String technicalKey, SalesDocument referenced) {

        /** Invoice (no referenced document). */
        public Source(SalesDocument document, List<SalesDocumentLine> lines,
                      Map<Long, List<SalesDocumentLineTax>> taxesByLine, Map<Long, String> productCodes,
                      Company company, BillingSettings settings, NumberingResolution resolution,
                      ThirdParty customer, List<String> customerTaxLevelCodes, String softwarePin, String technicalKey) {
            this(document, lines, taxesByLine, productCodes, company, settings, resolution, customer,
                    customerTaxLevelCodes, softwarePin, technicalKey, null);
        }
    }

    public static DianInvoiceData map(Source s) {
        SalesDocument d = s.document();
        if (d.getKind() == SalesDocumentKind.DS) fail("El documento soporte aun no se envia.", "BILLING_KIND_NOT_SUPPORTED");
        boolean note = d.getKind() == SalesDocumentKind.NC || d.getKind() == SalesDocumentKind.ND;
        if (d.getStatus() == SalesDocumentStatus.DRAFT || d.getNumber() == null) fail("El documento no ha sido emitido.", "BILLING_NOT_ISSUED");
        BillingSettings st = s.settings();
        if (blank(st.getSoftwareId())) fail("Falta el identificador del software (Software ID).", "BILLING_SOFTWARE_ID_MISSING");
        if (blank(st.getTaxLevelCodes())) fail("Faltan las responsabilidades fiscales del emisor (RUT casilla 53).", "BILLING_ISSUER_TAX_LEVEL_MISSING");
        NumberingResolution r = s.resolution();

        List<DianInvoiceData.Line> lines = new ArrayList<>();
        for (SalesDocumentLine l : s.lines()) {
            List<DianInvoiceData.LineTax> taxes = new ArrayList<>();
            for (SalesDocumentLineTax t : s.taxesByLine().getOrDefault(l.getId(), List.of())) {
                taxes.add(new DianInvoiceData.LineTax(t.getDianTaxCode(), TAX_NAMES.getOrDefault(t.getDianTaxCode(), "Otros"),
                        t.getRate(), t.getTaxableAmount(), t.getTaxAmount()));
            }
            String code = l.getProductId() == null ? null : s.productCodes().get(l.getProductId());
            lines.add(new DianInvoiceData.Line(l.getLineNo(), blank(code) ? "ZORU-" + l.getLineNo() : code,
                    l.getDescription(), l.getUnitCode(), l.getQuantity(), l.getUnitPrice(), l.getDiscountAmount(),
                    l.getLineExtensionAmount(), taxes));
        }
        if (lines.isEmpty()) fail("La factura no tiene lineas.", "BILLING_NO_LINES");

        DianInvoiceData.Resolution resolution = null;
        DianInvoiceData.Reference reference = null;
        if (note) {
            SalesDocument f = s.referenced();
            if (f == null || f.getNumber() == null || blank(f.getCufeCude()) || f.getIssueAt() == null) {
                fail("La nota no tiene una factura de referencia validada.", "BILLING_REFERENCE_MISSING");
            }
            if (!CorrectionConcepts.isValid(d.getKind(), d.getCorrectionConceptCode())) {
                fail("La nota no tiene un concepto de correccion valido.", "BILLING_CORRECTION_CONCEPT_MISSING");
            }
            String concept = d.getCorrectionConceptCode().trim();
            reference = new DianInvoiceData.Reference((f.getPrefix() == null ? "" : f.getPrefix()) + f.getNumber(),
                    f.getCufeCude(), f.getIssueAt().toLocalDate(), concept, CorrectionConcepts.label(d.getKind(), concept));
        } else {
            resolution = new DianInvoiceData.Resolution(r.getResolutionNumber(), r.getValidFrom(), r.getValidTo(), r.getRangeFrom(), r.getRangeTo());
        }

        return new DianInvoiceData(st.getEnvironment() == BillingEnvironment.PRODUCCION, st.getSoftwareId(),
                s.softwarePin(), note ? null : s.technicalKey(), resolution,
                d.getPrefix() == null ? "" : d.getPrefix(), d.getNumber(),
                d.getIssueAt().toLocalDate(), d.getIssueAt().toLocalTime().withNano(0), d.getDueDate(),
                d.getPaymentForm(), d.getPaymentMeansCode(), d.getCurrency(), d.getNotes(),
                supplier(s.company(), st), customer(s.customer(), s.customerTaxLevelCodes()), lines,
                d.getLineExtensionAmount(), d.getTaxExclusiveAmount(), d.getPayableAmount(), d.getKind(), reference);
    }

    static DianInvoiceData.Party supplier(Company c, BillingSettings st) {
        if (blank(c.getTaxId())) fail("La empresa no tiene NIT con digito de verificacion.", "BILLING_ISSUER_NIT_MISSING");
        // The DV is a function of the NIT: computed when the company was created without it, checked when it has one.
        String dv = String.valueOf(NitVerificationDigit.of(c.getTaxId()));
        if (!blank(c.getVerificationDigit()) && !dv.equals(c.getVerificationDigit().trim())) {
            fail("El digito de verificacion de la empresa no corresponde a su NIT.", "BILLING_ISSUER_NIT_MISSING");
        }
        boolean iva = c.getTaxRegime() == TaxRegime.VAT_REGISTERED || c.getTaxRegime() == TaxRegime.GRAND_TAXPAYER;
        String email = blank(st.getSenderEmail()) ? c.getEmail() : st.getSenderEmail();
        return new DianInvoiceData.Party("1", "31", digits(c.getTaxId()), dv, c.getLegalName(),
                st.getTaxLevelCodes().trim(), iva ? "01" : "ZZ", iva ? "IVA" : "No aplica",
                address(c.getAddress(), c.getCity(), "de la empresa"), email);
    }

    static DianInvoiceData.Party customer(ThirdParty t, List<String> taxLevelCodes) {
        if (t.getDocumentType() == null || blank(t.getDocumentNumber())) fail("El cliente no tiene tipo y numero de documento.", "BILLING_CUSTOMER_DOC_MISSING");
        boolean finalConsumer = DianInvoiceXmlBuilder.CONSUMIDOR_FINAL.equals(t.getDocumentNumber().trim());
        boolean juridica = !finalConsumer && ("JURIDICA".equals(t.getPersonType()) || "LEGAL".equals(t.getPersonType()));
        String docType = finalConsumer ? "13" : t.getDocumentType().getDianCode();
        boolean nit = "31".equals(docType);
        if (nit && t.getVerificationDigit() == null) fail("El cliente con NIT no tiene digito de verificacion.", "BILLING_CUSTOMER_DV_MISSING");
        boolean iva = !finalConsumer && (t.getTaxRegime() == TaxRegime.VAT_REGISTERED || t.getTaxRegime() == TaxRegime.GRAND_TAXPAYER);
        String levels = finalConsumer || taxLevelCodes == null || taxLevelCodes.isEmpty() ? "R-99-PN" : String.join(";", taxLevelCodes);
        String name = finalConsumer ? "consumidor o usuario final" : t.getLegalDisplayName();
        String email = blank(t.getBillingEmail()) ? t.getEmail() : t.getBillingEmail();
        DianInvoiceData.Address addr = finalConsumer || t.getCity() == null ? null : address(t.getAddress(), t.getCity(), "del cliente");
        return new DianInvoiceData.Party(juridica ? "1" : "2", docType, finalConsumer ? t.getDocumentNumber().trim() : digits(t.getDocumentNumber()),
                nit ? String.valueOf(t.getVerificationDigit()) : null, name, levels,
                iva ? "01" : "ZZ", iva ? "IVA" : "No aplica", addr, email);
    }

    private static DianInvoiceData.Address address(String line, City city, String whose) {
        if (city == null || blank(city.getCode())) fail("Falta la ciudad " + whose + ".", "BILLING_CITY_MISSING");
        DianLocations.Municipality m = DianLocations.municipality(city.getCode()).orElseThrow(() -> new InvalidOperationException(
                "La ciudad " + whose + " (" + city.getCode() + ") no esta en la tabla de municipios de la DIAN.", "BILLING_CITY_UNKNOWN"));
        return new DianInvoiceData.Address(blank(line) ? m.name() : line.trim(), m.code(), m.name(),
                m.departmentCode(), m.departmentName(), "CO", "Colombia");
    }

    private static String digits(String s) {
        return s.replaceAll("\\D", "");
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static void fail(String message, String code) {
        throw new InvalidOperationException(message, code);
    }
}
