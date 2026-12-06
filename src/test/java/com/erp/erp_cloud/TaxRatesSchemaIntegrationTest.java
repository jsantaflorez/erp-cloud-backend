package com.erp.erp_cloud;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** C5 paso 1: V21 gives every tax a rate version and every taxed line its applied rate. */
@Tag("integration")
@SpringBootTest
class TaxRatesSchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V21: todo impuesto tiene una tarifa vigente y toda línea con impuesto su tarifa aplicada")
    void everyTaxHasACurrentRateAndEveryTaxedLineItsRate() {
        Integer taxesWithoutCurrentRate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM taxes t WHERE NOT EXISTS (SELECT 1 FROM tax_rates r "
                        + "WHERE r.company_id = t.company_id AND r.tax_id = t.id AND r.valid_to IS NULL)",
                Integer.class);
        Integer taxedLinesWithoutRate = jdbc.queryForObject(
                "SELECT COUNT(*) FROM journal_entry_items WHERE tax_id IS NOT NULL AND tax_rate IS NULL",
                Integer.class);
        assertThat(taxesWithoutCurrentRate).isZero();
        assertThat(taxedLinesWithoutRate).isZero();
    }
}
