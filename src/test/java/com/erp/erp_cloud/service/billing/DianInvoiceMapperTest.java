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
import com.erp.erp_cloud.enums.IdentificationDocumentType;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.service.billing.dian.DianInvoiceData;
import com.erp.erp_cloud.service.billing.dian.DianInvoiceXmlBuilder;
import com.erp.erp_cloud.service.billing.dian.DianLocations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE paso 5.4: from ZORU entities to the data of the DIAN XML. */
class DianInvoiceMapperTest {

    @Test
    @DisplayName("Tabla de municipios de la DIAN: 1.124 municipios y nombres oficiales")
    void locations() {
        assertThat(DianLocations.size()).isEqualTo(1124);
        DianLocations.Municipality armenia = DianLocations.municipality("63001").orElseThrow();
        assertThat(armenia.name()).isEqualTo("ARMENIA");
        assertThat(armenia.departmentName()).isEqualTo("Quind\u00edo");
        assertThat(DianLocations.municipality("5001").orElseThrow().name()).isEqualTo("MEDELL\u00cdN");
        assertThat(DianLocations.municipality("99999")).isEmpty();
    }

    @Test
    @DisplayName("Factura a cliente con NIT: emisor, cliente, impuestos y totales pasan al XML")
    void nitCustomerInvoice() {
        DianInvoiceData d = DianInvoiceMapper.map(source(nitCustomer(), List.of("O-13")));
        assertThat(d.production()).isFalse();
        assertThat(d.prefix()).isEqualTo("SETP");
        assertThat(d.number()).isEqualTo(990000010L);
        assertThat(d.issueTime().toString()).isEqualTo("10:15:30");
        assertThat(d.supplier().docNumber()).isEqualTo("900692653");
        assertThat(d.supplier().dv()).isEqualTo("2");
        assertThat(d.supplier().taxLevelCodes()).isEqualTo("O-13;O-15");
        assertThat(d.supplier().address().cityName()).isEqualTo("ARMENIA");
        assertThat(d.supplier().address().departmentName()).isEqualTo("Quind\u00edo");
        assertThat(d.customer().additionalAccountId()).isEqualTo("1");
        assertThat(d.customer().docTypeCode()).isEqualTo("31");
        assertThat(d.customer().dv()).isEqualTo("7");
        assertThat(d.customer().taxLevelCodes()).isEqualTo("O-13");
        assertThat(d.lines()).hasSize(1);
        assertThat(d.lines().get(0).productCode()).isEqualTo("SERV-01");
        assertThat(d.lines().get(0).taxes().get(0).taxName()).isEqualTo("IVA");
        assertThat(DianInvoiceXmlBuilder.build(d).xml()).contains("<cbc:ID>SETP990000010</cbc:ID>");
    }

    @Test
    @DisplayName("Consumidor final: tipo 13, AdditionalAccountID 2, R-99-PN y sin direccion")
    void finalConsumerInvoice() {
        ThirdParty cf = nitCustomer();
        cf.setDocumentNumber("222222222222");
        cf.setDocumentType(IdentificationDocumentType.CC);
        cf.setPersonType("NATURAL");
        DianInvoiceData d = DianInvoiceMapper.map(source(cf, List.of()));
        assertThat(d.customer().additionalAccountId()).isEqualTo("2");
        assertThat(d.customer().docTypeCode()).isEqualTo("13");
        assertThat(d.customer().taxLevelCodes()).isEqualTo("R-99-PN");
        assertThat(d.customer().taxSchemeId()).isEqualTo("ZZ");
        assertThat(d.customer().address()).isNull();
        assertThat(DianInvoiceXmlBuilder.build(d).xml()).contains("<cac:PartyIdentification>");
    }

    @Test
    @DisplayName("DV del NIT: se calcula si la empresa no lo tiene y se rechaza si no corresponde")
    void issuerVerificationDigit() {
        assertThat(com.erp.erp_cloud.service.billing.dian.NitVerificationDigit.of("900692653")).isEqualTo(2);
        assertThat(com.erp.erp_cloud.service.billing.dian.NitVerificationDigit.of("800197268")).isEqualTo(4);
        DianInvoiceMapper.Source s = source(nitCustomer(), List.of());
        s.company().setVerificationDigit(null);
        assertThat(DianInvoiceMapper.map(s).supplier().dv()).isEqualTo("2");
        s.company().setVerificationDigit("5");
        assertThatThrownBy(() -> DianInvoiceMapper.map(s)).hasMessageContaining("no corresponde");
    }

    @Test
    @DisplayName("Datos faltantes se detienen antes de firmar, con mensaje y codigo")
    void missingData() {
        DianInvoiceMapper.Source s = source(nitCustomer(), List.of());
        s.settings().setTaxLevelCodes(null);
        assertThatThrownBy(() -> DianInvoiceMapper.map(s)).isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("casilla 53");

        DianInvoiceMapper.Source s2 = source(nitCustomer(), List.of());
        s2.company().getCity().setCode("99999");
        assertThatThrownBy(() -> DianInvoiceMapper.map(s2)).hasMessageContaining("tabla de municipios");

        DianInvoiceMapper.Source s3 = source(nitCustomer(), List.of());
        s3.document().setStatus(SalesDocumentStatus.DRAFT);
        s3.document().setNumber(null);
        assertThatThrownBy(() -> DianInvoiceMapper.map(s3)).hasMessageContaining("no ha sido emitido");
    }

    // ------------------------------------------------------------------ fixtures

    static City armenia() {
        City c = new City();
        c.setCode("63001");
        c.setName("ARMENIA-QUINDIO");
        return c;
    }

    static ThirdParty nitCustomer() {
        ThirdParty t = new ThirdParty();
        t.setDocumentType(IdentificationDocumentType.NIT);
        t.setDocumentNumber("800.123.456");
        t.setVerificationDigit(7);
        t.setPersonType("JURIDICA");
        t.setTaxRegime(TaxRegime.VAT_REGISTERED);
        t.setBusinessName("CLIENTE PRUEBA SAS");
        t.setAddress("Calle 1 # 2-3");
        t.setCity(armenia());
        t.setBillingEmail("facturas@cliente.co");
        return t;
    }

    static DianInvoiceMapper.Source source(ThirdParty customer, List<String> levels) {
        Company c = new Company();
        c.setLegalName("SIEWIN S.A.S.");
        c.setTaxId("900692653");
        c.setVerificationDigit("2");
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setAddress("Calle 19N 30-64");
        c.setCity(armenia());
        c.setEmail("contacto@siewin.co");

        BillingSettings st = new BillingSettings();
        st.setEnvironment(BillingEnvironment.HABILITACION);
        st.setSoftwareId("software-id");
        st.setTaxLevelCodes("O-13;O-15");

        NumberingResolution r = new NumberingResolution();
        r.setResolutionNumber("18760000001");
        r.setValidFrom(LocalDate.of(2019, 1, 19));
        r.setValidTo(LocalDate.of(2030, 1, 19));
        r.setRangeFrom(990000000L);
        r.setRangeTo(995000000L);

        SalesDocument doc = new SalesDocument();
        doc.setKind(SalesDocumentKind.FV);
        doc.setStatus(SalesDocumentStatus.ISSUED);
        doc.setPrefix("SETP");
        doc.setNumber(990000010L);
        doc.setIssueAt(LocalDateTime.of(2026, 12, 28, 10, 15, 30, 123_000_000));
        doc.setLineExtensionAmount(new BigDecimal("100000.00"));
        doc.setTaxExclusiveAmount(new BigDecimal("100000.00"));
        doc.setPayableAmount(new BigDecimal("119000.00"));

        SalesDocumentLine l = new SalesDocumentLine();
        l.setId(1L);
        l.setLineNo(1);
        l.setProductId(5L);
        l.setDescription("Servicio de soporte");
        l.setQuantity(BigDecimal.ONE);
        l.setUnitPrice(new BigDecimal("100000"));
        l.setLineExtensionAmount(new BigDecimal("100000.00"));
        SalesDocumentLineTax t = new SalesDocumentLineTax();
        t.setDianTaxCode("01");
        t.setRate(new BigDecimal("19"));
        t.setTaxableAmount(new BigDecimal("100000.00"));
        t.setTaxAmount(new BigDecimal("19000.00"));

        return new DianInvoiceMapper.Source(doc, List.of(l), Map.of(1L, List.of(t)), Map.of(5L, "SERV-01"),
                c, st, r, customer, levels, "pin", "clave-tecnica");
    }
}
