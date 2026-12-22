package com.erp.erp_cloud;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

/**
 * FE paso 3 (V29): the database itself enforces the rules approved on 2026-12-21. Each test rolls back.
 * Unique keys raise DataIntegrityViolationException; MySQL CHECK violations (error 3819) reach Spring as
 * UncategorizedSQLException, so those tests assert DataAccessException plus the constraint name.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class BillingSchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    private List<Long> companies() {
        return jdbc.queryForList("SELECT company_id FROM t_companies ORDER BY company_id LIMIT 2", Long.class);
    }

    private void resolution(long company, String kind, String prefix, long from, long to, String status) {
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, ?, ?, ?, ?, ?, '2026-01-01', '2027-12-31', ?, NOW(6))
                """, company, kind, prefix, from, to, from, status);
    }

    private void certificate(long company, String status) {
        jdbc.update("""
                INSERT INTO billing_certificates (company_id, secret_name, subject, issuer, serial_number,
                                                  valid_from, valid_to, status, created_at)
                VALUES (?, 'fe-test', 'CN=Test', 'CN=CA', '1', '2026-01-01', '2027-01-01', ?, NOW(6))
                """, company, status);
    }

    @Test
    @DisplayName("V29: una sola resolución ACTIVE por empresa + tipo + prefijo; las PENDING conviven")
    void oneActiveResolutionPerCompanyKindPrefix() {
        long a = companies().get(0);
        resolution(a, "FV", "ZT", 1, 1000, "ACTIVE");
        resolution(a, "FV", "ZT", 1001, 2000, "PENDING");
        resolution(a, "FV", "ZT", 2001, 3000, "PENDING");
        resolution(a, "NC", "ZT", 1, 1000, "ACTIVE");
        assertThatThrownBy(() -> resolution(a, "FV", "ZT", 3001, 4000, "ACTIVE"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("V29: dos empresas pueden tener el mismo prefijo activo")
    void samePrefixInTwoCompanies() {
        List<Long> cs = companies();
        assumeThat(cs).hasSize(2);
        resolution(cs.get(0), "FV", "ZT", 1, 1000, "ACTIVE");
        resolution(cs.get(1), "FV", "ZT", 1, 1000, "ACTIVE");
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM numbering_resolutions WHERE prefix = 'ZT' AND status = 'ACTIVE'", Integer.class);
        assertThat(n).isEqualTo(2);
    }

    @Test
    @DisplayName("V29: next_no no puede salirse del rango autorizado")
    void nextNoStaysInRange() {
        long a = companies().get(0);
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, 'FV', 'ZT', 1, 10, 12, '2026-01-01', '2027-12-31', 'PENDING', NOW(6))
                """, a)).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_numbering_resolutions_next");
    }

    @Test
    @DisplayName("V29: un solo certificado ACTIVE por empresa; el siguiente espera como PENDING")
    void oneActiveCertificatePerCompany() {
        long a = companies().get(0);
        certificate(a, "ACTIVE");
        certificate(a, "PENDING");
        certificate(a, "RETIRED");
        assertThatThrownBy(() -> certificate(a, "ACTIVE")).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("V29: products no maneja inventario (tracks_inventory siempre 0)")
    void productsHaveNoInventory() {
        long a = companies().get(0);
        jdbc.update("INSERT INTO products (company_id, code, name, created_at) VALUES (?, 'ZT-1', 'Prueba', NOW(6))", a);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO products (company_id, code, name, tracks_inventory, created_at) VALUES (?, 'ZT-2', 'Prueba', 1, NOW(6))", a))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("chk_products_no_inventory");
    }
}
