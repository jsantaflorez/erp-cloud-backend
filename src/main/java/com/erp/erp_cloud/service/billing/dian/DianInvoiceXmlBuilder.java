package com.erp.erp_cloud.service.billing.dian;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * FE paso 5.1: builds the UNSIGNED UBL 2.1 XML of an electronic sales invoice (Anexo Tecnico FEV 1.9,
 * modality "software propio"), with its CUFE, SoftwareSecurityCode and QR text. Ported from the spike that the
 * DIAN accepted in habilitacion on 2026-12-24 (SETP-990000002); the signature (ext:UBLExtension number 2,
 * left empty here) is added by the signer step.
 *
 * Rules learned in the spike, kept here on purpose:
 * - customer with AdditionalAccountID = 2 must carry cac:PartyIdentification (rule FAK61);
 * - ProviderID of the SoftwareProvider is the issuer's own NIT (software propio).
 *
 * Withholdings are NOT written: in a sales invoice they are practiced by the buyer and ZORU shows them only
 * in the PDF as informative (design 5.3).
 */
public final class DianInvoiceXmlBuilder {

    public static final String CONSUMIDOR_FINAL = "222222222222";
    static final String AGENCY = "schemeAgencyID=\"195\" schemeAgencyName=\"CO, DIAN (Direcci\u00f3n de Impuestos y Aduanas Nacionales)\"";
    static final String DIAN_NIT = "800197268";
    static final String QR_URL_HAB = "https://catalogo-vpfe-hab.dian.gov.co/document/searchqr?documentkey=";
    static final String QR_URL_PROD = "https://catalogo-vpfe.dian.gov.co/document/searchqr?documentkey=";
    static final String OFFSET = "-05:00";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    private DianInvoiceXmlBuilder() {}

    /** Unsigned XML plus the values derived from it. */
    public record Result(String xml, String cufe, String softwareSecurityCode, String qrText) {}

    public static Result build(DianInvoiceData d) {
        String numFac = d.prefix() + d.number();
        String fec = d.issueDate().toString();
        String hor = d.issueTime().format(TIME) + OFFSET;
        Map<String, BigDecimal> byCode = taxTotalsByCode(d.lines());
        // CUFE (invoice) uses the technical key of the resolution; CUDE (credit/debit note) the software PIN (11.4).
        String cufe = cufe(numFac, fec, hor, d.lineExtensionAmount(),
                byCode.getOrDefault("01", BigDecimal.ZERO), byCode.getOrDefault("04", BigDecimal.ZERO),
                byCode.getOrDefault("03", BigDecimal.ZERO), d.payableAmount(), d.supplier().docNumber(),
                d.customer().docNumber(), d.isNote() ? d.softwarePin() : d.technicalKey(), d.production() ? "1" : "2");
        String ssc = sha384(d.softwareId() + d.softwarePin() + numFac);
        BigDecimal iva = byCode.getOrDefault("01", BigDecimal.ZERO);
        BigDecimal others = sum(byCode.values()).subtract(iva);
        String qr = "NumFac=" + numFac + "\nFecFac=" + fec + "\nHorFac=" + hor
                + "\nNitFac=" + d.supplier().docNumber() + "\nDocAdq=" + d.customer().docNumber()
                + "\nValFac=" + amt(d.lineExtensionAmount()) + "\nValIva=" + amt(iva)
                + "\nValOtroIm=" + amt(others) + "\nValTolFac=" + amt(d.payableAmount())
                + (d.isNote() ? "\nCUDE=" : "\nCUFE=") + cufe + "\nQRCode=" + (d.production() ? QR_URL_PROD : QR_URL_HAB) + cufe;
        return new Result(xml(d, numFac, fec, hor, cufe, ssc, qr), cufe, ssc, qr);
    }

    /**
     * CUFE (Anexo 1.9, 11.2): SHA-384 of NumFac+FecFac+HorFac+ValFac+01+ValImp1+04+ValImp2+03+ValImp3+ValTot
     * +NitOFE+NumAdq+ClTec+TipoAmbiente. Taxes 01/04/03 always appear, 0.00 when absent.
     */
    public static String cufe(String numFac, String fec, String hor, BigDecimal valFac, BigDecimal iva,
                              BigDecimal inc, BigDecimal ica, BigDecimal valTot, String nitOfe, String numAdq,
                              String technicalKey, String tipoAmbiente) {
        return sha384(numFac + fec + hor + amt(valFac) + "01" + amt(iva) + "04" + amt(inc) + "03" + amt(ica)
                + amt(valTot) + nitOfe + numAdq + technicalKey + tipoAmbiente);
    }

    // ------------------------------------------------------------------ XML

    /** Root element, CustomizationID and ProfileID of each kind (Anexo 1.9: 6.1, 6.2, 6.3 and 13.2.5). */
    private static String root(DianInvoiceData d) {
        return switch (d.kind()) {
            case NC -> "CreditNote";
            case ND -> "DebitNote";
            default -> "Invoice";
        };
    }

    private static String customizationId(DianInvoiceData d) {
        return switch (d.kind()) {
            case NC -> "20"; // nota credito que referencia una factura electronica
            case ND -> "30"; // nota debito que referencia una factura electronica
            default -> "10";
        };
    }

    private static String profileId(DianInvoiceData d) {
        return switch (d.kind()) {
            case NC -> "DIAN 2.1: Nota Cr\u00e9dito de Factura Electr\u00f3nica de Venta";
            case ND -> "DIAN 2.1: Nota D\u00e9bito de Factura Electr\u00f3nica de Venta";
            default -> "DIAN 2.1: Factura Electr\u00f3nica de Venta";
        };
    }

    private static String xml(DianInvoiceData d, String numFac, String fec, String hor, String cufe, String ssc, String qr) {
        DianInvoiceData.Party s = d.supplier();
        DianInvoiceData.Resolution r = d.resolution();
        boolean note = d.isNote();
        if (note && d.reference() == null) throw new IllegalArgumentException("Una nota debe referenciar una factura");
        if (!note && r == null) throw new IllegalArgumentException("Una factura necesita su resolucion de numeracion");
        String root = root(d);
        String cur = esc(d.currency());
        StringBuilder x = new StringBuilder(8192);
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\"?>")
         .append("<").append(root).append(" xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:").append(root).append("-2\"")
         .append(" xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\"")
         .append(" xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\"")
         .append(" xmlns:ds=\"http://www.w3.org/2000/09/xmldsig#\"")
         .append(" xmlns:ext=\"urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2\"")
         .append(" xmlns:sts=\"dian:gov:co:facturaelectronica:Structures-2-1\"")
         .append(" xmlns:xades=\"http://uri.etsi.org/01903/v1.3.2#\" xmlns:xades141=\"http://uri.etsi.org/01903/v1.4.1#\"")
         .append(" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"")
         .append(" xsi:schemaLocation=\"urn:oasis:names:specification:ubl:schema:xsd:").append(root)
         .append("-2     http://docs.oasis-open.org/ubl/os-UBL-2.1/xsd/maindoc/UBL-").append(root).append("-2.1.xsd\">")
         // DIAN extension (the notes carry no numbering resolution: no sts:InvoiceControl)
         .append("<ext:UBLExtensions><ext:UBLExtension><ext:ExtensionContent><sts:DianExtensions>");
        if (!note) {
            x.append("<sts:InvoiceControl><sts:InvoiceAuthorization>").append(esc(r.number())).append("</sts:InvoiceAuthorization>")
             .append("<sts:AuthorizationPeriod><cbc:StartDate>").append(r.validFrom()).append("</cbc:StartDate><cbc:EndDate>")
             .append(r.validTo()).append("</cbc:EndDate></sts:AuthorizationPeriod>")
             .append("<sts:AuthorizedInvoices>");
            if (!d.prefix().isEmpty()) x.append("<sts:Prefix>").append(esc(d.prefix())).append("</sts:Prefix>");
            x.append("<sts:From>").append(r.rangeFrom()).append("</sts:From><sts:To>").append(r.rangeTo())
             .append("</sts:To></sts:AuthorizedInvoices></sts:InvoiceControl>");
        }
        x.append("<sts:InvoiceSource><cbc:IdentificationCode listAgencyID=\"6\" listAgencyName=\"United Nations Economic Commission for Europe\"")
         .append(" listSchemeURI=\"urn:oasis:names:specification:ubl:codelist:gc:CountryIdentificationCode-2.1\">CO</cbc:IdentificationCode></sts:InvoiceSource>")
         .append("<sts:SoftwareProvider><sts:ProviderID ").append(AGENCY).append(" schemeID=\"").append(esc(s.dv()))
         .append("\" schemeName=\"31\">").append(esc(s.docNumber())).append("</sts:ProviderID>")
         .append("<sts:SoftwareID ").append(AGENCY).append(">").append(esc(d.softwareId())).append("</sts:SoftwareID></sts:SoftwareProvider>")
         .append("<sts:SoftwareSecurityCode ").append(AGENCY).append(">").append(ssc).append("</sts:SoftwareSecurityCode>")
         .append("<sts:AuthorizationProvider><sts:AuthorizationProviderID ").append(AGENCY)
         .append(" schemeID=\"4\" schemeName=\"31\">").append(DIAN_NIT).append("</sts:AuthorizationProviderID></sts:AuthorizationProvider>")
         .append("<sts:QRCode>").append(esc(qr)).append("</sts:QRCode>")
         .append("</sts:DianExtensions></ext:ExtensionContent></ext:UBLExtension>")
         .append("<ext:UBLExtension><ext:ExtensionContent/></ext:UBLExtension></ext:UBLExtensions>")
         // header
         .append("<cbc:UBLVersionID>UBL 2.1</cbc:UBLVersionID><cbc:CustomizationID>").append(customizationId(d)).append("</cbc:CustomizationID>")
         .append("<cbc:ProfileID>").append(profileId(d)).append("</cbc:ProfileID>")
         .append("<cbc:ProfileExecutionID>").append(d.production() ? "1" : "2").append("</cbc:ProfileExecutionID>")
         .append("<cbc:ID>").append(esc(numFac)).append("</cbc:ID>")
         .append("<cbc:UUID schemeID=\"").append(d.production() ? "1" : "2").append("\" schemeName=\"").append(note ? "CUDE-SHA384" : "CUFE-SHA384").append("\">").append(cufe).append("</cbc:UUID>")
         .append("<cbc:IssueDate>").append(fec).append("</cbc:IssueDate><cbc:IssueTime>").append(hor).append("</cbc:IssueTime>");
        if (!note) {
            if (d.dueDate() != null) x.append("<cbc:DueDate>").append(d.dueDate()).append("</cbc:DueDate>");
            x.append("<cbc:InvoiceTypeCode>01</cbc:InvoiceTypeCode>");
        } else if (d.kind() == com.erp.erp_cloud.enums.SalesDocumentKind.NC) {
            x.append("<cbc:CreditNoteTypeCode>91</cbc:CreditNoteTypeCode>");
        }
        if (d.note() != null && !d.note().isBlank()) x.append("<cbc:Note>").append(esc(d.note())).append("</cbc:Note>");
        x.append("<cbc:DocumentCurrencyCode listAgencyID=\"6\" listAgencyName=\"United Nations Economic Commission for Europe\" listID=\"ISO 4217 Alpha\">")
         .append(cur).append("</cbc:DocumentCurrencyCode>")
         .append("<cbc:LineCountNumeric>").append(d.lines().size()).append("</cbc:LineCountNumeric>");
        if (note) {
            DianInvoiceData.Reference ref = d.reference();
            x.append("<cac:DiscrepancyResponse><cbc:ReferenceID>").append(esc(ref.number())).append("</cbc:ReferenceID>")
             .append("<cbc:ResponseCode>").append(esc(ref.conceptCode())).append("</cbc:ResponseCode>")
             .append("<cbc:Description>").append(esc(ref.description())).append("</cbc:Description></cac:DiscrepancyResponse>")
             .append("<cac:BillingReference><cac:InvoiceDocumentReference><cbc:ID>").append(esc(ref.number())).append("</cbc:ID>")
             .append("<cbc:UUID schemeName=\"CUFE-SHA384\">").append(esc(ref.cufe())).append("</cbc:UUID>")
             .append("<cbc:IssueDate>").append(ref.issueDate()).append("</cbc:IssueDate></cac:InvoiceDocumentReference></cac:BillingReference>");
        }
        x.append(supplier(s, d.prefix()))
         .append(customer(d.customer()))
         .append("<cac:PaymentMeans><cbc:ID>").append(esc(d.paymentForm())).append("</cbc:ID><cbc:PaymentMeansCode>")
         .append(esc(d.paymentMeansCode())).append("</cbc:PaymentMeansCode>");
        if (d.dueDate() != null) x.append("<cbc:PaymentDueDate>").append(d.dueDate()).append("</cbc:PaymentDueDate>");
        x.append("</cac:PaymentMeans>");
        x.append(taxTotals(allTaxes(d.lines()), cur));
        BigDecimal taxTotal = sum(taxTotalsByCode(d.lines()).values());
        // The debit note reports its totals in cac:RequestedMonetaryTotal (6.3).
        String totals = d.kind() == com.erp.erp_cloud.enums.SalesDocumentKind.ND ? "RequestedMonetaryTotal" : "LegalMonetaryTotal";
        x.append("<cac:").append(totals).append(">")
         .append("<cbc:LineExtensionAmount currencyID=\"").append(cur).append("\">").append(amt(d.lineExtensionAmount())).append("</cbc:LineExtensionAmount>")
         .append("<cbc:TaxExclusiveAmount currencyID=\"").append(cur).append("\">").append(amt(d.taxExclusiveAmount())).append("</cbc:TaxExclusiveAmount>")
         .append("<cbc:TaxInclusiveAmount currencyID=\"").append(cur).append("\">").append(amt(d.lineExtensionAmount().add(taxTotal))).append("</cbc:TaxInclusiveAmount>")
         .append("<cbc:PayableAmount currencyID=\"").append(cur).append("\">").append(amt(d.payableAmount())).append("</cbc:PayableAmount>")
         .append("</cac:").append(totals).append(">");
        for (DianInvoiceData.Line l : d.lines()) x.append(line(l, cur, d.kind()));
        return x.append("</").append(root).append(">").toString();
    }

    private static String supplier(DianInvoiceData.Party p, String prefix) {
        String id = AGENCY + " schemeID=\"" + esc(p.dv()) + "\" schemeName=\"31\"";
        String name = esc(p.registrationName());
        String addr = address(p.address());
        return "<cac:AccountingSupplierParty><cbc:AdditionalAccountID>" + esc(p.additionalAccountId()) + "</cbc:AdditionalAccountID><cac:Party>"
                + "<cac:PartyName><cbc:Name>" + name + "</cbc:Name></cac:PartyName>"
                + "<cac:PhysicalLocation><cac:Address>" + addr + "</cac:Address></cac:PhysicalLocation>"
                + "<cac:PartyTaxScheme><cbc:RegistrationName>" + name + "</cbc:RegistrationName>"
                + "<cbc:CompanyID " + id + ">" + esc(p.docNumber()) + "</cbc:CompanyID>"
                + "<cbc:TaxLevelCode listName=\"48\">" + esc(p.taxLevelCodes()) + "</cbc:TaxLevelCode>"
                + "<cac:RegistrationAddress>" + addr + "</cac:RegistrationAddress>"
                + taxScheme(p) + "</cac:PartyTaxScheme>"
                + "<cac:PartyLegalEntity><cbc:RegistrationName>" + name + "</cbc:RegistrationName>"
                + "<cbc:CompanyID " + id + ">" + esc(p.docNumber()) + "</cbc:CompanyID>"
                + "<cac:CorporateRegistrationScheme><cbc:ID>" + esc(prefix) + "</cbc:ID></cac:CorporateRegistrationScheme></cac:PartyLegalEntity>"
                + contact(p) + "</cac:Party></cac:AccountingSupplierParty>";
    }

    private static String customer(DianInvoiceData.Party p) {
        String id = AGENCY + (p.isNit() ? " schemeID=\"" + esc(p.dv()) + "\"" : "") + " schemeName=\"" + esc(p.docTypeCode()) + "\"";
        String name = esc(p.registrationName());
        StringBuilder x = new StringBuilder("<cac:AccountingCustomerParty><cbc:AdditionalAccountID>")
                .append(esc(p.additionalAccountId())).append("</cbc:AdditionalAccountID><cac:Party>");
        if ("2".equals(p.additionalAccountId())) {
            // FAK61: mandatory for persona natural / consumidor final.
            x.append("<cac:PartyIdentification><cbc:ID").append(p.isNit() ? " schemeID=\"" + esc(p.dv()) + "\"" : "")
             .append(" schemeName=\"").append(esc(p.docTypeCode())).append("\">").append(esc(p.docNumber()))
             .append("</cbc:ID></cac:PartyIdentification>");
        }
        x.append("<cac:PartyName><cbc:Name>").append(name).append("</cbc:Name></cac:PartyName>");
        if (p.address() != null) {
            x.append("<cac:PhysicalLocation><cac:Address>").append(address(p.address())).append("</cac:Address></cac:PhysicalLocation>");
        }
        x.append("<cac:PartyTaxScheme><cbc:RegistrationName>").append(name).append("</cbc:RegistrationName>")
         .append("<cbc:CompanyID ").append(id).append(">").append(esc(p.docNumber())).append("</cbc:CompanyID>")
         .append("<cbc:TaxLevelCode listName=\"").append("2".equals(p.additionalAccountId()) ? "49" : "48").append("\">")
         .append(esc(p.taxLevelCodes())).append("</cbc:TaxLevelCode>");
        if (p.address() != null) x.append("<cac:RegistrationAddress>").append(address(p.address())).append("</cac:RegistrationAddress>");
        x.append(taxScheme(p)).append("</cac:PartyTaxScheme>")
         .append("<cac:PartyLegalEntity><cbc:RegistrationName>").append(name).append("</cbc:RegistrationName>")
         .append("<cbc:CompanyID ").append(id).append(">").append(esc(p.docNumber())).append("</cbc:CompanyID></cac:PartyLegalEntity>")
         .append(contact(p)).append("</cac:Party></cac:AccountingCustomerParty>");
        return x.toString();
    }

    private static String taxScheme(DianInvoiceData.Party p) {
        return "<cac:TaxScheme><cbc:ID>" + esc(p.taxSchemeId()) + "</cbc:ID><cbc:Name>" + esc(p.taxSchemeName()) + "</cbc:Name></cac:TaxScheme>";
    }

    private static String contact(DianInvoiceData.Party p) {
        if (p.email() == null || p.email().isBlank()) return "";
        return "<cac:Contact><cbc:ElectronicMail>" + esc(p.email()) + "</cbc:ElectronicMail></cac:Contact>";
    }

    private static String address(DianInvoiceData.Address a) {
        return "<cbc:ID>" + esc(a.cityCode()) + "</cbc:ID><cbc:CityName>" + esc(a.cityName()) + "</cbc:CityName>"
                + "<cbc:CountrySubentity>" + esc(a.departmentName()) + "</cbc:CountrySubentity>"
                + "<cbc:CountrySubentityCode>" + esc(a.departmentCode()) + "</cbc:CountrySubentityCode>"
                + "<cac:AddressLine><cbc:Line>" + esc(a.line()) + "</cbc:Line></cac:AddressLine>"
                + "<cac:Country><cbc:IdentificationCode>" + esc(a.countryCode()) + "</cbc:IdentificationCode>"
                + "<cbc:Name languageID=\"es\">" + esc(a.countryName()) + "</cbc:Name></cac:Country>";
    }

    private static String line(DianInvoiceData.Line l, String cur, com.erp.erp_cloud.enums.SalesDocumentKind kind) {
        String tag = switch (kind) {
            case NC -> "CreditNoteLine";
            case ND -> "DebitNoteLine";
            default -> "InvoiceLine";
        };
        String qtyTag = switch (kind) {
            case NC -> "CreditedQuantity";
            case ND -> "DebitedQuantity";
            default -> "InvoicedQuantity";
        };
        boolean discount = l.discountAmount() != null && l.discountAmount().signum() > 0;
        if (discount && kind != com.erp.erp_cloud.enums.SalesDocumentKind.FV) {
            // In the note lines the schema puts the allowance after the taxes; ZORU does not use line discounts in notes.
            throw new IllegalArgumentException("Las notas no llevan descuentos por linea");
        }
        StringBuilder x = new StringBuilder("<cac:").append(tag).append("><cbc:ID>").append(l.lineNo()).append("</cbc:ID>")
                .append("<cbc:").append(qtyTag).append(" unitCode=\"").append(esc(l.unitCode())).append("\">").append(qty(l.quantity())).append("</cbc:").append(qtyTag).append(">")
                .append("<cbc:LineExtensionAmount currencyID=\"").append(cur).append("\">").append(amt(l.lineExtensionAmount())).append("</cbc:LineExtensionAmount>");
        if (discount) {
            BigDecimal gross = l.lineExtensionAmount().add(l.discountAmount());
            BigDecimal pct = l.discountAmount().multiply(BigDecimal.valueOf(100)).divide(gross, 2, RoundingMode.HALF_UP);
            x.append("<cac:AllowanceCharge><cbc:ID>1</cbc:ID><cbc:ChargeIndicator>false</cbc:ChargeIndicator>")
             .append("<cbc:AllowanceChargeReasonCode>11</cbc:AllowanceChargeReasonCode>")
             .append("<cbc:AllowanceChargeReason>Descuento</cbc:AllowanceChargeReason>")
             .append("<cbc:MultiplierFactorNumeric>").append(pct.toPlainString()).append("</cbc:MultiplierFactorNumeric>")
             .append("<cbc:Amount currencyID=\"").append(cur).append("\">").append(amt(l.discountAmount())).append("</cbc:Amount>")
             .append("<cbc:BaseAmount currencyID=\"").append(cur).append("\">").append(amt(gross)).append("</cbc:BaseAmount></cac:AllowanceCharge>");
        }
        x.append(taxTotals(l.taxes(), cur))
         .append("<cac:Item><cbc:Description>").append(esc(l.description())).append("</cbc:Description>")
         .append("<cac:StandardItemIdentification><cbc:ID schemeID=\"999\">").append(esc(l.productCode()))
         .append("</cbc:ID></cac:StandardItemIdentification></cac:Item>")
         .append("<cac:Price><cbc:PriceAmount currencyID=\"").append(cur).append("\">").append(amt(l.unitPrice())).append("</cbc:PriceAmount>")
         .append("<cbc:BaseQuantity unitCode=\"").append(esc(l.unitCode())).append("\">").append(qty(l.quantity())).append("</cbc:BaseQuantity></cac:Price>")
         .append("</cac:").append(tag).append(">");
        return x.toString();
    }

    /** One cac:TaxTotal per tributo, one cac:TaxSubtotal per rate inside it (codes and rates in stable order). */
    private static String taxTotals(List<DianInvoiceData.LineTax> taxes, String cur) {
        Map<String, Map<BigDecimal, BigDecimal[]>> grouped = new TreeMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (DianInvoiceData.LineTax t : taxes) {
            names.putIfAbsent(t.taxCode(), t.taxName());
            BigDecimal[] acc = grouped.computeIfAbsent(t.taxCode(), k -> new TreeMap<>())
                    .computeIfAbsent(t.percent().setScale(2, RoundingMode.HALF_UP), k -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            acc[0] = acc[0].add(t.taxableAmount());
            acc[1] = acc[1].add(t.taxAmount());
        }
        StringBuilder x = new StringBuilder();
        for (var byCode : grouped.entrySet()) {
            BigDecimal total = byCode.getValue().values().stream().map(a -> a[1]).reduce(BigDecimal.ZERO, BigDecimal::add);
            x.append("<cac:TaxTotal><cbc:TaxAmount currencyID=\"").append(cur).append("\">").append(amt(total)).append("</cbc:TaxAmount>");
            for (var byRate : byCode.getValue().entrySet()) {
                x.append("<cac:TaxSubtotal><cbc:TaxableAmount currencyID=\"").append(cur).append("\">").append(amt(byRate.getValue()[0])).append("</cbc:TaxableAmount>")
                 .append("<cbc:TaxAmount currencyID=\"").append(cur).append("\">").append(amt(byRate.getValue()[1])).append("</cbc:TaxAmount>")
                 .append("<cac:TaxCategory><cbc:Percent>").append(byRate.getKey().toPlainString()).append("</cbc:Percent>")
                 .append("<cac:TaxScheme><cbc:ID>").append(esc(byCode.getKey())).append("</cbc:ID><cbc:Name>")
                 .append(esc(names.get(byCode.getKey()))).append("</cbc:Name></cac:TaxScheme></cac:TaxCategory></cac:TaxSubtotal>");
            }
            x.append("</cac:TaxTotal>");
        }
        return x.toString();
    }

    // ------------------------------------------------------------------ helpers

    private static List<DianInvoiceData.LineTax> allTaxes(List<DianInvoiceData.Line> lines) {
        List<DianInvoiceData.LineTax> all = new ArrayList<>();
        for (DianInvoiceData.Line l : lines) all.addAll(l.taxes());
        return all;
    }

    static Map<String, BigDecimal> taxTotalsByCode(List<DianInvoiceData.Line> lines) {
        Map<String, BigDecimal> m = new TreeMap<>();
        for (DianInvoiceData.LineTax t : allTaxes(lines)) m.merge(t.taxCode(), t.taxAmount(), BigDecimal::add);
        return m;
    }

    private static BigDecimal sum(Iterable<BigDecimal> values) {
        BigDecimal s = BigDecimal.ZERO;
        for (BigDecimal v : values) s = s.add(v);
        return s;
    }

    static String amt(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    static String qty(BigDecimal v) {
        return v.setScale(6, RoundingMode.HALF_UP).toPlainString();
    }

    static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String sha384(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-384").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(96);
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-384 no disponible", e);
        }
    }
}
