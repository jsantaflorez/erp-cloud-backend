package com.erp.erp_cloud;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** C7 paso 1: V23 gives every third party its MAIN address and seeds Colombia's RUT responsibilities. */
@Tag("integration")
@SpringBootTest
class ThirdPartyChildrenSchemaIntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V23: todo tercero tiene su dirección principal igual a la de su ficha, y existe el catálogo CO")
    void everyThirdPartyHasItsMainAddress() {
        Integer withoutMain = jdbc.queryForObject("""
                SELECT COUNT(*) FROM third_parties t
                WHERE NOT EXISTS (SELECT 1 FROM third_party_addresses a
                                  WHERE a.company_id = t.company_id AND a.third_party_id = t.id
                                    AND a.address_type = 'MAIN' AND a.city_id = t.city_id
                                    AND COALESCE(a.address, '') = COALESCE(NULLIF(TRIM(t.address), ''), ''))
                """, Integer.class);
        Integer colombia = jdbc.queryForObject(
                "SELECT COUNT(*) FROM fiscal_responsibilities WHERE country_iso2 = 'CO' AND active = 1", Integer.class);
        assertThat(withoutMain).isZero();
        assertThat(colombia).isGreaterThanOrEqualTo(5);
    }
}
