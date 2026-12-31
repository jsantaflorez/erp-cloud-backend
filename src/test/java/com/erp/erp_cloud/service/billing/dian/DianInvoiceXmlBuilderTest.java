package com.erp.erp_cloud.service.billing.dian;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DianInvoiceXmlBuilderTest {

    static final String CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    static final String CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    static final String STS = "dian:gov:co:facturaelectronica:Structures-2-1";

    @Test
    @DisplayName("CUFE reproduce el ejemplo oficial del Anexo 1.9 (seccion 11.2)")
    void cufe_matchesAnnexExample() {
        String cufe = DianInvoiceXmlBuilder.cufe("323200000129", "2019-01-16", "10:53:10-05:00",
                new BigDecimal("1500000"), new BigDecimal("285000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("1785000"), "700085371", "800199436",
                "693ff6f2a553c3646a063436fd4dd9ded0311471", "1");
        assertThat(cufe).isEqualTo("8bb918b19ba22a694f1da11c643b5e9de39adf60311cf179179e9b33381030bcd4c3c3f156c506ed5908f9276f5bd9b4");
    }

    @Test
    @DisplayName("Consumidor final: PartyIdentification (FAK61), CUFE, codigo de seguridad y QR coherentes")
    void finalConsumer_invoice() throws Exception {
        DianInvoiceData d = data(finalConsumer(), List.of(
                line(1, "100000", "1", BigDecimal.ZERO, List.of(tax("01", "IVA", "19", "100000", "19000")))));
        DianInvoiceXmlBuilder.Result r = DianInvoiceXmlBuilder.build(d);
        Document doc = parse(r.xml());

        Element customer = first(doc.getDocumentElement(), CAC, "AccountingCustomerParty");
        Element pid = first(customer, CAC, "PartyIdentification");
        assertThat(text(pid, CBC, "ID")).isEqualTo("222222222222");
        assertThat(first(pid, CBC, "ID").getAttribute("schemeName")).isEqualTo("13");

        String expectedCufe = DianInvoiceXmlBuilder.cufe("SETP990000010", "2026-12-26", "10:15:00-05:00",
                new BigDecimal("100000"), new BigDecimal("19000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("119000"), "900692653", "222222222222", "clave-tec", "2");
        assertThat(r.cufe()).isEqualTo(expectedCufe);
        assertThat(text(doc.getDocumentElement(), CBC, "UUID")).isEqualTo(expectedCufe);
        assertThat(text(doc.getDocumentElement(), CBC, "ProfileExecutionID")).isEqualTo("2");
        assertThat(r.softwareSecurityCode()).isEqualTo(DianInvoiceXmlBuilder.sha384("soft-id" + "pin-1" + "SETP990000010"));
        assertThat(text(doc.getDocumentElement(), STS, "SoftwareSecurityCode")).isEqualTo(r.softwareSecurityCode());
        assertThat(r.qrText()).contains("CUFE=" + expectedCufe).contains("ValTolFac=119000.00")
                .contains("catalogo-vpfe-hab.dian.gov.co");
        assertThat(r.xml()).doesNotContain("&#13;").doesNotContain("\r");
        assertThat(text(first(doc.getDocumentElement(), CAC, "LegalMonetaryTotal"), CBC, "TaxInclusiveAmount")).isEqualTo("119000.00");
    }

    @Test
    @DisplayName("Impuestos: un TaxTotal por tributo y un TaxSubtotal por tarifa; el CUFE usa IVA e INC")
    void taxes_groupedByCodeAndRate() throws Exception {
        DianInvoiceData d = data(nitCustomer(), List.of(
                line(1, "100000", "1", BigDecimal.ZERO, List.of(tax("01", "IVA", "19", "100000", "19000"))),
                line(2, "50000", "1", BigDecimal.ZERO, List.of(tax("01", "IVA", "5", "50000", "2500"))),
                line(3, "20000", "1", BigDecimal.ZERO, List.of(tax("04", "INC", "8", "20000", "1600")))));
        DianInvoiceXmlBuilder.Result r = DianInvoiceXmlBuilder.build(d);
        Document doc = parse(r.xml());

        NodeList headerTotals = childrenNamed(doc.getDocumentElement(), CAC, "TaxTotal");
        assertThat(headerTotals.getLength()).isEqualTo(2);
        Element iva = (Element) headerTotals.item(0);
        assertThat(text(iva, CBC, "TaxAmount")).isEqualTo("21500.00");
        assertThat(iva.getElementsByTagNameNS(CAC, "TaxSubtotal").getLength()).isEqualTo(2);
        assertThat(text((Element) headerTotals.item(1), CBC, "TaxAmount")).isEqualTo("1600.00");

        String expectedCufe = DianInvoiceXmlBuilder.cufe("SETP990000010", "2026-12-26", "10:15:00-05:00",
                new BigDecimal("170000"), new BigDecimal("21500"), new BigDecimal("1600"), BigDecimal.ZERO,
                new BigDecimal("193100"), "900692653", "800123456", "clave-tec", "2");
        assertThat(r.cufe()).isEqualTo(expectedCufe);
        assertThat(r.qrText()).contains("ValIva=21500.00").contains("ValOtroIm=1600.00");
    }

    @Test
    @DisplayName("Cliente con NIT: sin PartyIdentification, CompanyID con DV y lista 48")
    void nitCustomer_noPartyIdentification() throws Exception {
        DianInvoiceData d = data(nitCustomer(), List.of(
                line(1, "100000", "1", BigDecimal.ZERO, List.of(tax("01", "IVA", "19", "100000", "19000")))));
        Document doc = parse(DianInvoiceXmlBuilder.build(d).xml());
        Element customer = first(doc.getDocumentElement(), CAC, "AccountingCustomerParty");
        assertThat(customer.getElementsByTagNameNS(CAC, "PartyIdentification").getLength()).isZero();
        Element companyId = first(first(customer, CAC, "PartyTaxScheme"), CBC, "CompanyID");
        assertThat(companyId.getAttribute("schemeID")).isEqualTo("7");
        assertThat(companyId.getAttribute("schemeName")).isEqualTo("31");
        assertThat(first(customer, CBC, "TaxLevelCode").getAttribute("listName")).isEqualTo("48");
    }

    @Test
    @DisplayName("Descuento de linea como AllowanceCharge y escape de caracteres especiales")
    void discount_andEscaping() throws Exception {
        DianInvoiceData.Line l = new DianInvoiceData.Line(1, "P-1", "Tornillos <M8> & tuercas", "94",
                new BigDecimal("2"), new BigDecimal("50000"), new BigDecimal("10000"), new BigDecimal("90000"),
                List.of(tax("01", "IVA", "19", "90000", "17100")));
        DianInvoiceData d = data(nitCustomer(), List.of(l));
        String xml = DianInvoiceXmlBuilder.build(d).xml();
        Document doc = parse(xml);
        Element line = first(doc.getDocumentElement(), CAC, "InvoiceLine");
        Element ac = first(line, CAC, "AllowanceCharge");
        assertThat(text(ac, CBC, "Amount")).isEqualTo("10000.00");
        assertThat(text(ac, CBC, "BaseAmount")).isEqualTo("100000.00");
        assertThat(text(ac, CBC, "MultiplierFactorNumeric")).isEqualTo("10.00");
        assertThat(text(line, CBC, "Description")).isEqualTo("Tornillos <M8> & tuercas");
        assertThat(text(line, CBC, "InvoicedQuantity")).isEqualTo("2.000000");
    }

    @Test
    @DisplayName("CUDE: arma la misma cadena del ejemplo de nota debito del Anexo 1.9 (seccion 11.4.5)")
    void cude_buildsAnnexDebitNoteString() {
        String cude = DianInvoiceXmlBuilder.cufe("ND1001", "2019-01-18", "10:58:00-05:00",
                new BigDecimal("30000.00"), BigDecimal.ZERO, new BigDecimal("2400.00"), BigDecimal.ZERO,
                new BigDecimal("32400.00"), "900197264", "10254102", "10201", "2");
        // Cadena concatenada tal como la publica el anexo (el hash impreso en el ejemplo no se pudo confirmar).
        assertThat(cude).isEqualTo(DianInvoiceXmlBuilder.sha384(
                "ND10012019-01-1810:58:00-05:0030000.00010.00042400.00030.0032400.0090019726410254102102012"));
    }

    @Test
    @DisplayName("Nota credito: raiz CreditNote, tipo 20/91, CUDE con el PIN, referencia a la factura y sin InvoiceControl")
    void creditNote() throws Exception {
        DianInvoiceData d = note(com.erp.erp_cloud.enums.SalesDocumentKind.NC, List.of(
                line(1, "100000", "1", BigDecimal.ZERO, List.of(tax("01", "IVA", "19", "100000", "19000")))));
        DianInvoiceXmlBuilder.Result r = DianInvoiceXmlBuilder.build(d);
        Document doc = parse(r.xml());
        Element root = doc.getDocumentElement();
        assertThat(root.getLocalName()).isEqualTo("CreditNote");
        assertThat(root.getNamespaceURI()).isEqualTo("urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2");
        assertThat(text(root, CBC, "CustomizationID")).isEqualTo("20");
        assertThat(text(root, CBC, "ProfileID")).isEqualTo("DIAN 2.1: Nota Cr\u00e9dito de Factura Electr\u00f3nica de Venta");
        assertThat(text(root, CBC, "CreditNoteTypeCode")).isEqualTo("91");
        assertThat(first(root, CBC, "UUID").getAttribute("schemeName")).isEqualTo("CUDE-SHA384");
        assertThat(root.getElementsByTagNameNS(STS, "InvoiceControl").getLength()).isZero();
        assertThat(root.getElementsByTagNameNS(CBC, "InvoiceTypeCode").getLength()).isZero();

        String expected = DianInvoiceXmlBuilder.cufe("NC1", "2026-12-26", "10:15:00-05:00",
                new BigDecimal("100000"), new BigDecimal("19000"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("119000"), "900692653", "800123456", "pin-1", "2");
        assertThat(r.cufe()).isEqualTo(expected);
        assertThat(r.qrText()).contains("CUDE=" + expected);

        Element discrepancy = first(root, CAC, "DiscrepancyResponse");
        assertThat(text(discrepancy, CBC, "ReferenceID")).isEqualTo("SETP990000010");
        assertThat(text(discrepancy, CBC, "ResponseCode")).isEqualTo("2");
        Element ref = first(first(root, CAC, "BillingReference"), CAC, "InvoiceDocumentReference");
        assertThat(text(ref, CBC, "ID")).isEqualTo("SETP990000010");
        assertThat(first(ref, CBC, "UUID").getAttribute("schemeName")).isEqualTo("CUFE-SHA384");
        assertThat(text(ref, CBC, "UUID")).isEqualTo("cufe-de-la-factura");
        assertThat(text(ref, CBC, "IssueDate")).isEqualTo("2026-12-20");
        assertThat(text(first(root, CAC, "CreditNoteLine"), CBC, "CreditedQuantity")).isEqualTo("1.000000");
        assertThat(root.getElementsByTagNameNS(CAC, "LegalMonetaryTotal").getLength()).isEqualTo(1);
    }

    @Test
    @DisplayName("Nota debito: raiz DebitNote, tipo 30, RequestedMonetaryTotal y DebitedQuantity; sin descuentos de linea")
    void debitNote() throws Exception {
        DianInvoiceData d = note(com.erp.erp_cloud.enums.SalesDocumentKind.ND, List.of(
                line(1, "30000", "1", BigDecimal.ZERO, List.of())));
        Document doc = parse(DianInvoiceXmlBuilder.build(d).xml());
        Element root = doc.getDocumentElement();
        assertThat(root.getLocalName()).isEqualTo("DebitNote");
        assertThat(text(root, CBC, "CustomizationID")).isEqualTo("30");
        assertThat(root.getElementsByTagNameNS(CBC, "CreditNoteTypeCode").getLength()).isZero();
        assertThat(text(first(root, CAC, "RequestedMonetaryTotal"), CBC, "PayableAmount")).isEqualTo("30000.00");
        assertThat(root.getElementsByTagNameNS(CAC, "LegalMonetaryTotal").getLength()).isZero();
        assertThat(text(first(root, CAC, "DebitNoteLine"), CBC, "DebitedQuantity")).isEqualTo("1.000000");

        DianInvoiceData withDiscount = note(com.erp.erp_cloud.enums.SalesDocumentKind.ND, List.of(
                line(1, "30000", "1", new BigDecimal("1000"), List.of())));
        assertThatThrownBy(() -> DianInvoiceXmlBuilder.build(withDiscount)).hasMessageContaining("descuentos");
    }

    // ------------------------------------------------------------------ fixtures

    static DianInvoiceData note(com.erp.erp_cloud.enums.SalesDocumentKind kind, List<DianInvoiceData.Line> lines) {
        DianInvoiceData f = data(nitCustomer(), lines);
        return new DianInvoiceData(false, "soft-id", "pin-1", null, null, kind.name(), 1L, f.issueDate(), f.issueTime(),
                null, "1", "10", "COP", null, f.supplier(), f.customer(), lines, f.lineExtensionAmount(),
                f.taxExclusiveAmount(), f.payableAmount(), kind,
                new DianInvoiceData.Reference("SETP990000010", "cufe-de-la-factura", LocalDate.of(2026, 12, 20), "2",
                        "Anulacion de factura electronica"));
    }

    static DianInvoiceData data(DianInvoiceData.Party customer, List<DianInvoiceData.Line> lines) {
        BigDecimal lineExt = lines.stream().map(DianInvoiceData.Line::lineExtensionAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal taxable = lines.stream().filter(l -> !l.taxes().isEmpty()).map(DianInvoiceData.Line::lineExtensionAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal tax = lines.stream().flatMap(l -> l.taxes().stream()).map(DianInvoiceData.LineTax::taxAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new DianInvoiceData(false, "soft-id", "pin-1", "clave-tec",
                new DianInvoiceData.Resolution("18760000001", LocalDate.of(2019, 1, 19), LocalDate.of(2030, 1, 19), 990000000L, 995000000L),
                "SETP", 990000010L, LocalDate.of(2026, 12, 26), LocalTime.of(10, 15), null, "1", "10", "COP",
                "Prueba ZORU & Cia", supplier(), customer, lines, lineExt, taxable, lineExt.add(tax));
    }

    static DianInvoiceData.Address armenia() {
        return new DianInvoiceData.Address("Calle 19N 30-64", "63001", "Armenia", "63", "Quind\u00edo", "CO", "Colombia");
    }

    static DianInvoiceData.Party supplier() {
        return new DianInvoiceData.Party("1", "31", "900692653", "2", "SIEWIN S.A.S.", "R-99-PN", "01", "IVA", armenia(), "facturas@zorusaas.com");
    }

    static DianInvoiceData.Party finalConsumer() {
        return new DianInvoiceData.Party("2", "13", DianInvoiceXmlBuilder.CONSUMIDOR_FINAL, null, "consumidor o usuario final",
                "R-99-PN", "ZZ", "No aplica", null, null);
    }

    static DianInvoiceData.Party nitCustomer() {
        return new DianInvoiceData.Party("1", "31", "800123456", "7", "Cliente & Hijos S.A.S.", "O-13", "01", "IVA", armenia(), "cliente@example.com");
    }

    static DianInvoiceData.Line line(int no, String price, String qty, BigDecimal discount, List<DianInvoiceData.LineTax> taxes) {
        BigDecimal ext = new BigDecimal(price).multiply(new BigDecimal(qty)).subtract(discount);
        return new DianInvoiceData.Line(no, "P-" + no, "Producto " + no, "94", new BigDecimal(qty), new BigDecimal(price), discount, ext, taxes);
    }

    static DianInvoiceData.LineTax tax(String code, String name, String pct, String base, String amount) {
        return new DianInvoiceData.LineTax(code, name, new BigDecimal(pct), new BigDecimal(base), new BigDecimal(amount));
    }

    // ------------------------------------------------------------------ DOM helpers

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    static Element first(Element parent, String ns, String name) {
        Element e = (Element) parent.getElementsByTagNameNS(ns, name).item(0);
        assertThat(e).as(name).isNotNull();
        return e;
    }

    static String text(Element parent, String ns, String name) {
        return first(parent, ns, name).getTextContent();
    }

    /** Direct children only (header TaxTotal, not the ones inside InvoiceLine). */
    static NodeList childrenNamed(Element parent, String ns, String name) {
        Document doc = parent.getOwnerDocument();
        org.w3c.dom.DocumentFragment frag = doc.createDocumentFragment();
        List<org.w3c.dom.Node> found = new java.util.ArrayList<>();
        for (org.w3c.dom.Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && ns.equals(n.getNamespaceURI()) && name.equals(n.getLocalName())) found.add(n.cloneNode(true));
        }
        found.forEach(frag::appendChild);
        return frag.getChildNodes();
    }
}
