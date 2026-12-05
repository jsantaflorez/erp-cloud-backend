package com.erp.erp_cloud;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** C4 paso 1: V20 leaves every company in COP and every line with a currency. */
@Tag("integration")
@SpringBootTest
class CurrencySchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V20: las empresas quedan en COP y toda línea tiene moneda")
    void existingDataStaysInCop() {
        Integer companiesNotCop = jdbc.queryForObject(
                "SELECT COUNT(*) FROM t_companies WHERE functional_currency <> 'COP'", Integer.class);
        Integer linesWithoutCurrency = jdbc.queryForObject(
                "SELECT COUNT(*) FROM journal_entry_items WHERE currency IS NULL OR currency = ''", Integer.class);
        Integer rates = jdbc.queryForObject("SELECT COUNT(*) FROM exchange_rates", Integer.class);
        assertThat(companiesNotCop).isZero();
        assertThat(linesWithoutCurrency).isZero();
        assertThat(rates).isNotNull();
    }
}
