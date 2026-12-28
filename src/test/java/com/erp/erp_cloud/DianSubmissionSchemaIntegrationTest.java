package com.erp.erp_cloud;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.service.billing.BillingFileCounterService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FE paso 5.4 (V31, approved 2026-12-28): one attempt per number, query by track_id, Storage paths only under
 * company/&lt;id&gt;/ and the yearly file consecutive. Each test creates its own companies and rolls back.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class DianSubmissionSchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BillingFileCounterService fileCounter;
    @PersistenceContext private EntityManager em;

    private Long company() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("FE V31 " + s);
        c.setTaxId("6" + Math.abs(s.hashCode() % 100000000));
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult());
        c.setEmail("v31." + s + "@prueba.zoru");
        c.setTenantId("v31-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        return c.getId();
    }

    private Long document(Long company) {
        Long city = jdbc.queryForObject("SELECT MIN(id) FROM cities", Long.class);
        jdbc.update("""
                INSERT INTO third_parties (company_id, active, document_number, document_type, person_type, tax_regime, city_id)
                VALUES (?, 1, ?, 'NIT', 'JURIDICA', 'CORPORATE', ?)
                """, company, String.valueOf(Math.abs(UUID.randomUUID().hashCode() % 1000000000)), city);
        Long customer = jdbc.queryForObject("SELECT MAX(id) FROM third_parties WHERE company_id = ?", Long.class, company);
        jdbc.update("INSERT INTO sales_documents (company_id, kind, status, customer_id, created_at) VALUES (?, 'FV', 'DRAFT', ?, NOW(6))",
                company, customer);
        return jdbc.queryForObject("SELECT MAX(id) FROM sales_documents WHERE company_id = ?", Long.class, company);
    }

    private void attempt(Long company, Long doc, int attempt, String trackId, String responseObject) {
        jdbc.update("""
                INSERT INTO dian_submissions (company_id, document_id, attempt, channel, environment, operation, track_id,
                                              sent_at, outcome, response_object, created_at)
                VALUES (?, ?, ?, 'DIAN_DIRECT', 'HABILITACION', 'SEND_TEST_SET', ?, NOW(6), 'IN_PROCESS', ?, NOW(6))
                """, company, doc, attempt, trackId, responseObject);
    }

    @Test
    @DisplayName("V31: un solo intento por numero y documento; el track_id se consulta por indice")
    void uniqueAttemptAndTrackIndex() {
        Long a = company();
        Long doc = document(a);
        attempt(a, doc, 1, "zip-1", null);
        attempt(a, doc, 2, "zip-2", "company/" + a + "/2026/12/" + doc + "/respuesta-2.xml");
        assertThatThrownBy(() -> attempt(a, doc, 2, "zip-3", null)).isInstanceOf(DataIntegrityViolationException.class);
        Integer idx = jdbc.queryForObject("""
                SELECT COUNT(*) FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'dian_submissions'
                  AND index_name = 'idx_dian_submissions_track' AND column_name = 'track_id'
                """, Integer.class);
        assertThat(idx).isEqualTo(1);
    }

    @Test
    @DisplayName("V31: rutas de Storage solo bajo company/<empresa>/ (intentos y XML firmado)")
    void storagePathsBelongToTheCompany() {
        Long a = company();
        Long b = company();
        Long doc = document(a);
        assertThatThrownBy(() -> attempt(a, doc, 1, "zip-1", "company/" + b + "/2026/12/1/x.xml"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_dian_submissions_object");
        assertThatThrownBy(() -> jdbc.update("UPDATE sales_documents SET signed_xml_object = ? WHERE id = ?",
                "otra/ruta/x.xml", doc))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_sales_documents_xml_object");
        jdbc.update("UPDATE sales_documents SET signed_xml_object = ?, xml_file_name = ? WHERE id = ?",
                "company/" + a + "/2026/12/" + doc + "/fv.xml", "fv0900692653000260000000A.xml", doc);
    }

    @Test
    @DisplayName("V31: el consecutivo de archivos sube por empresa y ano y arranca en 1 cada ano")
    void fileCounterPerCompanyAndYear() {
        Long a = company();
        Long b = company();
        assertThat(fileCounter.next(a, 2026)).isEqualTo(1);
        assertThat(fileCounter.next(a, 2026)).isEqualTo(2);
        assertThat(fileCounter.next(b, 2026)).isEqualTo(1);
        assertThat(fileCounter.next(a, 2027)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("UPDATE billing_file_counters SET next_value = 0 WHERE company_id = ?", a))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_billing_file_counters_range");
    }
}
