package com.erp.erp_cloud.security;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.service.StandardProfileSeeder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Alta de empresas, paso 1: StandardProfile (Java) and the migrations
 * (V10 + V18 + V24 + V25) give the same matrix, and the seeder creates the 5
 * standard profiles of a new company, idempotently.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class StandardProfileMatrixIntegrationTest {

    @Autowired private EntityManager em;
    @Autowired private StandardProfileSeeder seeder;

    private static Set<String> codesOf(Role r) {
        return r.getPermissions().stream().map(Permission::getCode).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("Cada perfil estándar de la base tiene exactamente los permisos de StandardProfile")
    void databaseMatchesEnum() {
        List<Role> standard = em.createQuery(
                "SELECT r FROM Role r WHERE r.systemRole = true", Role.class).getResultList();
        for (Role r : standard) {
            if (!StandardProfile.isStandard(r.getCode())) {
                continue;
            }
            assertThat(codesOf(r))
                    .as("company %s, profile %s", r.getCompany().getId(), r.getCode())
                    .isEqualTo(new HashSet<>(StandardProfile.valueOf(r.getCode()).permissionCodes()));
        }
    }

    @Test
    @DisplayName("El sembrador crea los 5 perfiles estándar de una empresa nueva y no duplica al repetirse")
    void seedsNewCompany() {
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("PERFILES PRUEBA " + suffix);
        c.setTaxId("9" + Math.abs(suffix.hashCode() % 100000000));
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(city);
        c.setEmail("perfiles." + suffix + "@prueba.zoru");
        c.setTenantId("perfiles-" + suffix);
        c.setActive(true);
        em.persist(c);
        em.flush();

        Map<StandardProfile, Role> first = seeder.seed(c.getId());
        Map<StandardProfile, Role> second = seeder.seed(c.getId());
        em.flush();

        assertThat(first).hasSize(StandardProfile.values().length);
        for (StandardProfile p : StandardProfile.values()) {
            Role r = first.get(p);
            assertThat(r.isSystemRole()).isTrue();
            assertThat(r.getName()).isEqualTo(p.defaultName());
            assertThat(codesOf(r)).isEqualTo(new HashSet<>(p.permissionCodes()));
            assertThat(second.get(p).getId()).isEqualTo(r.getId());
        }
        Long count = em.createQuery("SELECT COUNT(r) FROM Role r WHERE r.company.id = :c", Long.class)
                .setParameter("c", c.getId()).getSingleResult();
        assertThat(count).isEqualTo(StandardProfile.values().length);
    }
}
