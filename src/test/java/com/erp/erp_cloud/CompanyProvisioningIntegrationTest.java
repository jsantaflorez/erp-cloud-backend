package com.erp.erp_cloud;

import com.erp.erp_cloud.entity.ChartOfAccounts;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.entity.User;
import com.erp.erp_cloud.entity.UserRole;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.security.StandardProfile;
import com.erp.erp_cloud.service.StandardProfileSeeder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Alta de empresas, paso 3: a company created through the platform endpoint
 * works from second zero -- its new administrator signs in, finds the PUC and
 * the 5 basic document types, posts a voucher and closes the month (which
 * builds its monthly summary). Without the platform flag the endpoint is 403.
 * Everything runs in one transaction that is rolled back.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.security.rate-limit.enabled=false")
class CompanyProvisioningIntegrationTest {

    private static final String PASSWORD = "AltaEmpresa2026!";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private StandardProfileSeeder seeder;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    @Test
    @DisplayName("Empresa creada desde la plataforma: el admin entra, ve PUC y tipos, contabiliza y cierra el mes")
    void newCompanyWorksFromSecondZero() throws Exception {
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();

        // A platform administrator, signed in to some "home" company.
        Company home = company("PLATAFORMA CASA " + suffix, "8" + Math.abs(suffix.hashCode() % 100000000), city);
        Role homeAdmin = seeder.seed(home.getId()).get(StandardProfile.COMPANY_ADMIN);
        String platformEmail = "plataforma." + suffix + "@prueba.zoru";
        user(platformEmail, home, homeAdmin, true);
        String homeEmail = "nocasa." + suffix + "@prueba.zoru";
        user(homeEmail, home, homeAdmin, false);
        em.flush();

        String nit = "7" + Math.abs((suffix + "x").hashCode() % 100000000);
        String newAdmin = "admin.alta." + suffix + "@prueba.zoru";
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("legalName", "Empresa Alta " + suffix);
        req.put("taxId", nit);
        req.put("taxRegime", "VAT_REGISTERED");
        req.put("cityId", city.getId());
        req.put("email", "contacto." + suffix + "@prueba.zoru");
        req.put("chartTemplate", "COMERCIAL");
        req.put("adminEmail", newAdmin);
        req.put("adminFirstName", "Admin");
        req.put("adminLastName", "Alta");
        req.put("adminPassword", PASSWORD);

        // Without the platform flag: forbidden.
        String plainToken = login(homeEmail, home.getId());
        assertThat(status("/api/v1/platform/companies", req, plainToken)).isEqualTo(403);

        // With it: created, with profiles, PUC, document types and admin.
        String platformToken = login(platformEmail, home.getId());
        JsonNode created = call("/api/v1/platform/companies", req, platformToken, 200);
        Long companyId = created.path("companyId").asLong();
        assertThat(created.path("profiles")).hasSize(StandardProfile.values().length);
        assertThat(created.path("accountsImported").asInt()).isGreaterThan(100);
        assertThat(created.path("adminCreated").asBoolean()).isTrue();

        // The new administrator works in the new company. Test-only: the whole
        // test is one transaction, so the persistence context still holds the
        // new user without the role the provisioning just granted; in the app
        // the sign-in is a separate request that reads it fresh.
        em.flush();
        em.clear();
        String token = login(newAdmin, companyId);
        String types = getBody("/api/v1/document-types", token);
        for (String code : List.of("CE", "RC", "NC", "CC", "FV")) {
            assertThat(types).contains("\"code\":\"" + code + "\"");
        }
        List<ChartOfAccounts> cash = em.createQuery("""
                SELECT a FROM ChartOfAccounts a
                WHERE a.company.id = :c AND a.postingAccount = true AND a.active = true
                  AND a.requiresThirdParty = false AND a.requiresCostCenter = false AND a.code LIKE '11%'
                ORDER BY a.code""", ChartOfAccounts.class)
                .setParameter("c", companyId).setMaxResults(2).getResultList();
        assertThat(cash).as("posting accounts 11xx in the imported PUC").hasSize(2);
        Long ceId = em.createQuery("SELECT d.id FROM DocumentType d WHERE d.company.id = :c AND d.code = 'CE'", Long.class)
                .setParameter("c", companyId).getSingleResult();

        LocalDate day = LocalDate.now().minusMonths(1).withDayOfMonth(15);
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("entryDate", day.toString());
        entry.put("documentTypeId", ceId);
        entry.put("description", "Primer comprobante " + suffix);
        entry.put("items", List.of(
                Map.of("accountId", cash.get(0).getId(), "debit", 1000, "credit", 0),
                Map.of("accountId", cash.get(1).getId(), "debit", 0, "credit", 1000)));
        JsonNode posted = call("/api/v1/journal-entries", entry, token, 200, 201);
        assertThat(posted.path("documentNumber").asString()).startsWith("CE");

        call("/api/v1/accounting-periods/" + day.getYear() + "/" + day.getMonthValue() + "/close",
                Map.of("notes", "Cierre de prueba"), token, 200);
        em.flush();
        Integer summarized = jdbc.queryForObject(
                "SELECT COUNT(*) FROM accounting_periods WHERE company_id = ? AND year = ? AND month = ? "
                        + "AND is_open = 0 AND balances_built_at IS NOT NULL",
                Integer.class, companyId, day.getYear(), day.getMonthValue());
        assertThat(summarized).isEqualTo(1);
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private Company company(String name, String nit, City city) {
        Company c = new Company();
        c.setLegalName(name);
        c.setTaxId(nit);
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(city);
        c.setEmail("casa." + suffix + "@prueba.zoru");
        c.setTenantId("casa-" + suffix);
        c.setActive(true);
        em.persist(c);
        em.flush();
        return c;
    }

    private void user(String email, Company company, Role role, boolean platformAdmin) {
        User u = new User();
        u.setEmail(email);
        u.setPasswordHash(new BCryptPasswordEncoder().encode(PASSWORD));
        u.setFirstName("Plataforma");
        u.setLastName("Prueba");
        u.setActive(true);
        u.setPlatformAdmin(platformAdmin);
        u.setCreatedBy(0L);
        u.setUpdatedBy(0L);
        em.persist(u);
        UserRole ur = new UserRole();
        ur.setUser(u);
        ur.setRole(role);
        ur.setCompany(company);
        ur.setCreatedBy(0L);
        ur.setUpdatedBy(0L);
        em.persist(ur);
        u.getUserRoles().add(ur);
    }

    private String login(String email, Long companyId) throws Exception {
        JsonNode step1 = call("/api/auth/login", Map.of("email", email, "password", PASSWORD), null, 200);
        JsonNode step2 = call("/api/auth/select-company", Map.of("companyId", companyId),
                step1.path("preAuthToken").asString(), 200);
        return step2.path("token").asString();
    }

    private MockHttpServletResponse send(boolean isGet, String url, Object body, String token) throws Exception {
        int q = url.indexOf('?');
        MockHttpServletRequestBuilder r = (isGet ? get(url) : post(url))
                .servletPath(q < 0 ? url : url.substring(0, q))
                .contentType(MediaType.APPLICATION_JSON);
        if (body != null) r = r.content(objectMapper.writeValueAsString(body));
        if (token != null) r = r.header("Authorization", "Bearer " + token);
        return mockMvc.perform(r).andReturn().getResponse();
    }

    private int status(String url, Object body, String token) throws Exception {
        return send(false, url, body, token).getStatus();
    }

    private JsonNode call(String url, Object body, String token, int... ok) throws Exception {
        MockHttpServletResponse res = send(false, url, body, token);
        String text = res.getContentAsString(StandardCharsets.UTF_8);
        boolean good = false;
        for (int s : ok) good |= res.getStatus() == s;
        assertThat(good).as(res.getStatus() + " " + text).isTrue();
        JsonNode node = objectMapper.readTree(text);
        return node.has("data") && node.has("success") ? node.get("data") : node;
    }

    private String getBody(String url, String token) throws Exception {
        MockHttpServletResponse res = send(true, url, null, token);
        assertThat(res.getStatus()).as(url).isEqualTo(200);
        return res.getContentAsString(StandardCharsets.UTF_8);
    }
}
