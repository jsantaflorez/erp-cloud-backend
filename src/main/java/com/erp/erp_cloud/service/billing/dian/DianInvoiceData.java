package com.erp.erp_cloud.service.billing.dian;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * FE paso 5.1: everything the UBL 2.1 builder needs for one electronic sales invoice (Anexo Tecnico FEV 1.9),
 * already resolved from the database. Pure data: no entities, no secrets lookup, no Spring. The mapping from
 * SalesDocument / Company / ThirdParty to this record is a separate step, so the XML rules can be unit-tested alone.
 *
 * @param production  true = DIAN production (TipoAmbiente 1), false = habilitacion (2)
 * @param softwarePin plain PIN (resolved from Secret Manager by the caller; never logged)
 * @param technicalKey clave tecnica of the numbering range (idem)
 */
public record DianInvoiceData(
        boolean production,
        String softwareId,
        String softwarePin,
        String technicalKey,
        Resolution resolution,
        String prefix,
        long number,
        LocalDate issueDate,
        LocalTime issueTime,
        LocalDate dueDate,
        String paymentForm,
        String paymentMeansCode,
        String currency,
        String note,
        Party supplier,
        Party customer,
        List<Line> lines,
        BigDecimal lineExtensionAmount,
        BigDecimal taxExclusiveAmount,
        BigDecimal payableAmount,
        com.erp.erp_cloud.enums.SalesDocumentKind kind,
        Reference reference) {

    /** Invoice (FV) without reference: the original constructor. */
    public DianInvoiceData(boolean production, String softwareId, String softwarePin, String technicalKey,
                           Resolution resolution, String prefix, long number, LocalDate issueDate, LocalTime issueTime,
                           LocalDate dueDate, String paymentForm, String paymentMeansCode, String currency, String note,
                           Party supplier, Party customer, List<Line> lines, BigDecimal lineExtensionAmount,
                           BigDecimal taxExclusiveAmount, BigDecimal payableAmount) {
        this(production, softwareId, softwarePin, technicalKey, resolution, prefix, number, issueDate, issueTime, dueDate,
                paymentForm, paymentMeansCode, currency, note, supplier, customer, lines, lineExtensionAmount,
                taxExclusiveAmount, payableAmount, com.erp.erp_cloud.enums.SalesDocumentKind.FV, null);
    }

    public boolean isNote() {
        return kind == com.erp.erp_cloud.enums.SalesDocumentKind.NC || kind == com.erp.erp_cloud.enums.SalesDocumentKind.ND;
    }

    /**
     * Invoice a credit/debit note refers to (cac:BillingReference) and why (cac:DiscrepancyResponse).
     *
     * @param number      prefix + number of the invoice
     * @param cufe        CUFE of the invoice
     * @param conceptCode concepto de correccion (13.2.7.4 NC, 13.2.7.5 ND)
     */
    public record Reference(String number, String cufe, LocalDate issueDate, String conceptCode, String description) {}

    /** Numbering resolution printed in sts:InvoiceControl. */
    public record Resolution(String number, LocalDate validFrom, LocalDate validTo, long rangeFrom, long rangeTo) {}

    /**
     * Supplier or customer.
     *
     * @param additionalAccountId "1" persona juridica, "2" persona natural (also consumidor final)
     * @param docTypeCode DIAN identification type (13.2.1): "31" NIT, "13" cedula...
     * @param dv verification digit, only for NIT ("31"); null otherwise
     * @param taxLevelCodes responsabilidades fiscales separated by ';' (13.2.6.1), e.g. "O-13;O-15" or "R-99-PN"
     * @param taxSchemeId "01" IVA or "ZZ" no aplica (13.2.6.2)
     * @param address may be null for a customer without registered address (consumidor final)
     */
    public record Party(String additionalAccountId, String docTypeCode, String docNumber, String dv,
                        String registrationName, String taxLevelCodes, String taxSchemeId, String taxSchemeName,
                        Address address, String email) {
        public boolean isNit() {
            return "31".equals(docTypeCode);
        }
    }

    /** @param cityCode DANE municipality code (5 digits); departmentCode its first 2 digits. */
    public record Address(String line, String cityCode, String cityName, String departmentCode,
                          String departmentName, String countryCode, String countryName) {}

    public record Line(int lineNo, String productCode, String description, String unitCode,
                       BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount,
                       BigDecimal lineExtensionAmount, List<LineTax> taxes) {}

    /** @param taxCode DIAN tributo (13.2.2): "01" IVA, "04" INC, "03" ICA... */
    public record LineTax(String taxCode, String taxName, BigDecimal percent, BigDecimal taxableAmount,
                          BigDecimal taxAmount) {}
}
