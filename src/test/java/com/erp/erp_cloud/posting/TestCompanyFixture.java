package com.erp.erp_cloud.posting;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.enums.TaxRegime;
import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * Throwaway company for the posting integration tests. posting_requests has
 * a FK to t_companies, and the CI database is empty (no company 4 as in the
 * developer's PC), so each test creates its own company, committed (the relay
 * runs in its own transactions), and deletes it afterwards.
 */
final class TestCompanyFixture {

    private TestCompanyFixture() {
    }

    static Long create(EntityManager em, PlatformTransactionManager txManager) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return new TransactionTemplate(txManager).execute(s -> {
            City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class)
                    .setMaxResults(1).getSingleResult();
            Company c = new Company();
            c.setLegalName("C3 PRUEBA " + suffix);
            c.setTaxId("9" + Math.abs(suffix.hashCode() % 100000000));
            c.setTaxRegime(TaxRegime.VAT_REGISTERED);
            c.setCity(city);
            c.setEmail("c3." + suffix + "@prueba.zoru");
            c.setTenantId("c3-" + suffix);
            c.setActive(true);
            em.persist(c);
            em.flush();
            return c.getId();
        });
    }

    static void delete(JdbcTemplate jdbc, Long companyId) {
        if (companyId == null) {
            return;
        }
        jdbc.update("DELETE FROM posting_requests WHERE company_id = ?", companyId);
        jdbc.update("DELETE FROM t_companies WHERE company_id = ?", companyId);
    }
}
