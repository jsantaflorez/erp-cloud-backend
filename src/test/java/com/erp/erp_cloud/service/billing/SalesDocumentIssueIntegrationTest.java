package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.dto.billing.SalesDraftRequest;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.exception.InvalidOperationException;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE paso 4: draft -> issue takes consecutive numbers and hands over to the PENDING resolution. Rolls back. */
@Tag("integration")
@SpringBootTest
@Transactional
class SalesDocumentIssueIntegrationTest {

    @Autowired private SalesDocumentService service;
    @Autowired private JdbcTemplate jdbc;
    @PersistenceContext private EntityManager em;

    private Long companyId;
    private Long customerId;

    @BeforeEach
    void setUp() {
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();
        String s = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("FE EMISION " + s);
        c.setTaxId("6" + Math.abs(s.hashCode() % 100000000));
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(city);
        c.setEmail("emi." + s + "@prueba.zoru");
        c.setTenantId("emi-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        companyId = c.getId();
        TenantContext.setContext(c);
        jdbc.update("""
                INSERT INTO third_parties (company_id, active, document_number, document_type, person_type, tax_regime, city_id)
                VALUES (?, 1, '222222222222', 'CC', 'NATURAL', 'VAT_NOT_REGISTERED', ?)
                """, companyId, city.getId());
        customerId = jdbc.queryForObject("SELECT MAX(id) FROM third_parties WHERE company_id = ?", Long.class, companyId);
        resolution("ACTIVE", 1, 2);
        resolution("PENDING", 3, 10);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void resolution(String status, long from, long to) {
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, 'FV', 'ZT', ?, ?, ?, '2020-01-01', '2099-12-31', ?, NOW(6))
                """, companyId, from, to, from, status);
    }

    private SalesDocument draft() {
        return service.saveDraft(new SalesDraftRequest(null, SalesDocumentKind.FV, customerId, "1", "10", null, null, null, null,
                List.of(new SalesDraftRequest.Line(null, "Servicio", null, new BigDecimal("1"), new BigDecimal("50000"),
                        null, null, List.of())),
                List.of()));
    }

    @Test
    @DisplayName("Borrador sin número; al emitir toma 1, 2 y luego el relevo de la PENDING (3)")
    void issueTakesConsecutiveNumbersAndHandsOver() {
        SalesDocument d1 = draft();
        assertThat(d1.getNumber()).isNull();
        assertThat(d1.getPayableAmount()).isEqualByComparingTo("50000.00");

        assertThat(service.issue(d1.getId(), "ZT").getNumber()).isEqualTo(1L);
        assertThat(service.issue(draft().getId(), "ZT").getNumber()).isEqualTo(2L);
        SalesDocument d3 = service.issue(draft().getId(), "ZT");
        assertThat(d3.getNumber()).isEqualTo(3L);
        assertThat(d3.getStatus()).isEqualTo(SalesDocumentStatus.ISSUED);

        Integer active = jdbc.queryForObject(
                "SELECT COUNT(*) FROM numbering_resolutions WHERE company_id = ? AND status = 'ACTIVE'", Integer.class, companyId);
        assertThat(active).isEqualTo(1);
    }

    private SalesDocument note(SalesDocumentKind kind, Long invoiceId, String concept, String amount) {
        return service.saveDraft(new SalesDraftRequest(null, kind, customerId, "1", "10", null, null, invoiceId, concept,
                List.of(new SalesDraftRequest.Line(null, "Ajuste", null, BigDecimal.ONE, new BigDecimal(amount), null, null, List.of())),
                List.of()));
    }

    @Test
    @DisplayName("Notas: exigen factura aceptada y concepto; tope del saldo; anulacion por el saldo completo; numeracion NC")
    void notesRules() {
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, 'NC', 'NC', 1, 1000, 1, '2020-01-01', '2099-12-31', 'ACTIVE', NOW(6))
                """, companyId);
        SalesDocument invoice = service.issue(draft().getId(), "ZT"); // 50.000
        assertThatThrownBy(() -> note(SalesDocumentKind.NC, invoice.getId(), "1", "10000"))
                .hasMessageContaining("no esta aceptada");
        jdbc.update("UPDATE sales_documents SET status = 'ACCEPTED', cufe_cude = 'cufe-x' WHERE id = ?", invoice.getId());
        em.clear();

        assertThatThrownBy(() -> note(SalesDocumentKind.NC, null, "1", "10000")).hasMessageContaining("debe referenciar");
        assertThatThrownBy(() -> note(SalesDocumentKind.NC, invoice.getId(), "9", "10000")).hasMessageContaining("concepto");
        assertThatThrownBy(() -> note(SalesDocumentKind.NC, invoice.getId(), "1", "60000")).hasMessageContaining("supera el saldo");
        assertThatThrownBy(() -> note(SalesDocumentKind.NC, invoice.getId(), "2", "20000")).hasMessageContaining("saldo completo");

        SalesDocument first = service.issue(note(SalesDocumentKind.NC, invoice.getId(), "1", "20000").getId(), "");
        assertThat(first.getPrefix()).isEqualTo("NC");
        assertThat(first.getNumber()).isEqualTo(1L);
        assertThat(first.getCorrectionConceptCode()).isEqualTo("1");
        // Remaining balance 30.000: a second note of 40.000 is too much; an annulment must be exactly 30.000.
        assertThatThrownBy(() -> note(SalesDocumentKind.NC, invoice.getId(), "4", "40000")).hasMessageContaining("30000");
        SalesDocument annul = service.issue(note(SalesDocumentKind.NC, invoice.getId(), "2", "30000").getId(), "");
        assertThat(annul.getNumber()).isEqualTo(2L);

        assertThatThrownBy(() -> service.saveDraft(new SalesDraftRequest(null, SalesDocumentKind.ND, customerId, "1", "10", null, null,
                invoice.getId(), "1", List.of(new SalesDraftRequest.Line(null, "Intereses", null, BigDecimal.ONE,
                new BigDecimal("5000"), new BigDecimal("100"), null, List.of())), List.of())))
                .hasMessageContaining("descuento");
    }

    @Test
    @DisplayName("Un documento emitido no se puede volver a emitir ni modificar")
    void issuedIsFrozen() {
        SalesDocument d = service.issue(draft().getId(), "ZT");
        assertThatThrownBy(() -> service.issue(d.getId(), "ZT")).isInstanceOf(InvalidOperationException.class);
        assertThatThrownBy(() -> service.saveDraft(new SalesDraftRequest(d.getId(), SalesDocumentKind.FV, customerId, "1", "10",
                null, null, null, null,
                List.of(new SalesDraftRequest.Line(null, "Otro", null, BigDecimal.ONE, BigDecimal.TEN, null, null, List.of())),
                List.of()))).isInstanceOf(InvalidOperationException.class);
    }
}
