package com.erp.erp_cloud;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.enums.TaxRegime;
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
 * FE paso 4 (V30): rules the database enforces on sales documents (approved 2026-12-23). Each test
 * creates its own companies and rolls back (the CI database is empty). UNIQUE/FK violations raise
 * DataIntegrityViolationException; CHECK violations (MySQL 3819) arrive as UncategorizedSQLException.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class SalesDocumentSchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @PersistenceContext private EntityManager em;

    private Long cityId() {
        return em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult().getId();
    }

    private Long company() {
        String s = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("FE V30 " + s);
        c.setTaxId("7" + Math.abs(s.hashCode() % 100000000));
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(em.find(City.class, cityId()));
        c.setEmail("v30." + s + "@prueba.zoru");
        c.setTenantId("v30-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        return c.getId();
    }

    private Long customer(Long company) {
        jdbc.update("""
                INSERT INTO third_parties (company_id, active, document_number, document_type, person_type, tax_regime, city_id)
                VALUES (?, 1, ?, 'NIT', 'JURIDICA', 'CORPORATE', ?)
                """, company, String.valueOf(Math.abs(UUID.randomUUID().hashCode() % 1000000000)), cityId());
        return jdbc.queryForObject("SELECT MAX(id) FROM third_parties WHERE company_id = ?", Long.class, company);
    }

    private void doc(Long company, Long customer, String status, String prefix, Long number) {
        jdbc.update("""
                INSERT INTO sales_documents (company_id, kind, status, prefix, number, issue_at, customer_id, created_at)
                VALUES (?, 'NC', ?, ?, ?, CASE WHEN ? = 'DRAFT' THEN NULL ELSE NOW(6) END, ?, NOW(6))
                """, company, status, prefix, number, status, customer);
    }

    @Test
    @DisplayName("V30: varios borradores sin número conviven; un número emitido no se repite")
    void draftsWithoutNumberAndUniqueNumber() {
        Long a = company();
        Long cust = customer(a);
        doc(a, cust, "DRAFT", null, null);
        doc(a, cust, "DRAFT", null, null);
        doc(a, cust, "ISSUED", "NC", 1L);
        assertThatThrownBy(() -> doc(a, cust, "ISSUED", "NC", 1L)).isInstanceOf(DataIntegrityViolationException.class);
        Integer drafts = jdbc.queryForObject("SELECT COUNT(*) FROM sales_documents WHERE company_id = ? AND status = 'DRAFT'", Integer.class, a);
        assertThat(drafts).isEqualTo(2);
    }

    @Test
    @DisplayName("V30: un documento emitido exige número; un borrador no puede tenerlo")
    void numberingFollowsStatus() {
        Long a = company();
        Long cust = customer(a);
        assertThatThrownBy(() -> doc(a, cust, "ISSUED", null, null))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_sales_documents_numbered");
        assertThatThrownBy(() -> doc(a, cust, "DRAFT", "NC", 5L))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("chk_sales_documents_draft_unnumbered");
    }

    @Test
    @DisplayName("V30: el cliente debe ser de la misma empresa (FK compuesta)")
    void customerOfAnotherCompanyIsRejected() {
        Long a = company();
        Long b = company();
        Long customerOfB = customer(b);
        assertThatThrownBy(() -> doc(a, customerOfB, "DRAFT", null, null)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("V30: una nota no puede referenciar un documento de otra empresa")
    void referenceOfAnotherCompanyIsRejected() {
        Long a = company();
        Long b = company();
        Long custB = customer(b);
        doc(b, custB, "DRAFT", null, null);
        Long docOfB = jdbc.queryForObject("SELECT MAX(id) FROM sales_documents WHERE company_id = ?", Long.class, b);
        Long custA = customer(a);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO sales_documents (company_id, kind, status, customer_id, referenced_document_id, created_at)
                VALUES (?, 'NC', 'DRAFT', ?, ?, NOW(6))
                """, a, custA, docOfB)).isInstanceOf(DataIntegrityViolationException.class);
    }
}
