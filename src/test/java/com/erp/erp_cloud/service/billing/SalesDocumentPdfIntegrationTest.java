package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.dto.billing.SalesDraftRequest;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.security.context.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** FE paso 7: graphic representation of a draft and of an issued invoice. Rolls back. */
@Tag("integration")
@SpringBootTest
@Transactional
class SalesDocumentPdfIntegrationTest {

    @Autowired private SalesDocumentService service;
    @Autowired private SalesDocumentPdfService pdf;
    @Autowired private JdbcTemplate jdbc;
    @PersistenceContext private EntityManager em;

    private Long companyId;
    private Long customerId;

    @BeforeEach
    void setUp() {
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();
        String s = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("FE PDF " + s);
        c.setTaxId("5" + Math.abs(s.hashCode() % 100000000));
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(city);
        c.setEmail("pdf." + s + "@prueba.zoru");
        c.setTenantId("pdf-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        companyId = c.getId();
        TenantContext.setContext(c);
        jdbc.update("""
                INSERT INTO third_parties (company_id, active, document_number, document_type, person_type, tax_regime, city_id, business_name)
                VALUES (?, 1, '900123456', 'NIT', 'JURIDICA', 'CORPORATE', ?, 'CLIENTE DE PRUEBA SAS')
                """, companyId, city.getId());
        customerId = jdbc.queryForObject("SELECT MAX(id) FROM third_parties WHERE company_id = ?", Long.class, companyId);
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, resolution_number, resolution_date, prefix, range_from, range_to,
                                                   next_no, valid_from, valid_to, status, created_at)
                VALUES (?, 'FV', '18760000001', '2026-01-01', 'ZT', 1, 1000, 1, '2020-01-01', '2099-12-31', 'ACTIVE', NOW(6))
                """, companyId);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private SalesDocument draft() {
        return service.saveDraft(new SalesDraftRequest(null, SalesDocumentKind.FV, customerId, "1", "10", null, "Gracias por su compra", null, null,
                List.of(new SalesDraftRequest.Line(null, "Servicio de contabilidad", null, new BigDecimal("2"), new BigDecimal("150000"),
                        null, null, List.of())),
                List.of()));
    }

    @Test
    @DisplayName("Un borrador se imprime con marca de agua y sin número")
    void draftHasWatermark() {
        SalesDocument d = draft();
        String html = pdf.html(d.getId());
        assertThat(html).contains("BORRADOR - SIN VALIDEZ").contains("CLIENTE DE PRUEBA SAS").contains("$ 300.000,00");
        byte[] bytes = pdf.pdf(d.getId());
        assertThat(new String(bytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("Una factura emitida con CUFE muestra número, resolución, CUFE y QR")
    void issuedShowsNumberResolutionCufeAndQr() {
        SalesDocument d = service.issue(draft().getId(), "ZT");
        jdbc.update("UPDATE sales_documents SET cufe_cude = ? WHERE id = ?", "a".repeat(96), d.getId());
        em.clear();
        String html = pdf.html(d.getId());
        assertThat(html).doesNotContain("BORRADOR - SIN VALIDEZ")
                .contains("No. ZT1")
                .contains("Resolución DIAN No. 18760000001")
                .contains("a".repeat(96))
                .contains("data:image/png;base64,");
        assertThat(pdf.pdf(d.getId()).length).isGreaterThan(2000);
    }
}
