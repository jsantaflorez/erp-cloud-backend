package com.erp.erp_cloud.security;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.entity.User;
import com.erp.erp_cloud.entity.UserRole;
import com.erp.erp_cloud.enums.TaxRegime;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * FE paso 5.4 D2 (V33, approved 2026-12-28): only the Administrador profile has INVOICE_READ / INVOICE_ISSUE by
 * default; the accounting profiles do not. Checked in the database (role matrix) and through the API.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.security.rate-limit.enabled=false")
class InvoicePermissionIntegrationTest {

    private static final String PASSWORD = "Facturacion2026!";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("V33: los permisos de facturacion existen y por defecto solo los tiene el Administrador")
    void defaultMatrix() {
        assertThat(StandardProfile.COMPANY_ADMIN.permissionCodes()).contains(Perm.C_INVOICE_READ, Perm.C_INVOICE_ISSUE);
        for (StandardProfile p : List.of(StandardProfile.ACCOUNTANT, StandardProfile.DIGITADOR, StandardProfile.VIEWER)) {
            assertThat(p.permissionCodes()).doesNotContain(Perm.C_INVOICE_READ, Perm.C_INVOICE_ISSUE);
        }
        Integer catalog = jdbc.queryForObject(
                "SELECT COUNT(*) FROM permissions WHERE code IN ('INVOICE_READ','INVOICE_ISSUE')", Integer.class);
        assertThat(catalog).isEqualTo(2);
        Integer nonAdmin = jdbc.queryForObject("""
                SELECT COUNT(*) FROM role_permissions rp JOIN roles r ON r.id = rp.role_id
                JOIN permissions p ON p.id = rp.permission_id
                WHERE p.code IN ('INVOICE_READ','INVOICE_ISSUE') AND r.code IN ('ACCOUNTANT','DIGITADOR','VIEWER')
                """, Integer.class);
        assertThat(nonAdmin).isZero();
    }

    @Test
    @DisplayName("API: sin INVOICE_READ no se ve; con solo INVOICE_READ se ve pero no se factura")
    void apiEnforcesInvoicePermissions() throws Exception {
        String s = UUID.randomUUID().toString().substring(0, 8);
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();
        Company company = new Company();
        company.setLegalName("FE PERMISOS " + s);
        company.setTaxId("7" + String.format("%08d", Math.abs(s.hashCode() % 100000000)));
        company.setTaxRegime(TaxRegime.VAT_REGISTERED);
        company.setCity(city);
        company.setEmail("permisos." + s + "@prueba.zoru");
        company.setTenantId("fe-permisos-" + s);
        company.setActive(true);
        em.persist(company);

        List<Permission> accounting = em.createQuery("SELECT p FROM Permission p WHERE p.code IN :c", Permission.class)
                .setParameter("c", StandardProfile.ACCOUNTANT.permissionCodes()).getResultList();
        List<Permission> readOnlyInvoices = em.createQuery("SELECT p FROM Permission p WHERE p.code IN :c", Permission.class)
                .setParameter("c", List.of(Perm.C_INVOICE_READ, Perm.C_MASTER_DATA_READ)).getResultList();
        String contador = "contador." + s + "@prueba.zoru";
        String consulta = "consulta.fe." + s + "@prueba.zoru";
        user(company, contador, "ACCOUNTANT", accounting, s + "a");
        user(company, consulta, "FE_CONSULTA", readOnlyInvoices, s + "b");
        em.flush();

        String tokenContador = login(contador, company.getId());
        assertThat(status(get("/api/v1/sales-documents"), tokenContador)).isEqualTo(403);

        String tokenConsulta = login(consulta, company.getId());
        assertThat(status(get("/api/v1/sales-documents"), tokenConsulta)).isEqualTo(200);
        assertThat(status(post("/api/v1/sales-documents").contentType(MediaType.APPLICATION_JSON).content("{}"), tokenConsulta)).isEqualTo(403);
        assertThat(status(post("/api/v1/sales-documents/1/send"), tokenConsulta)).isEqualTo(403);
        assertThat(status(get("/api/v1/billing/settings"), tokenConsulta)).isEqualTo(403);
    }

    // ------------------------------------------------------------------ helpers

    private void user(Company company, String email, String roleCode, List<Permission> permissions, String tag) {
        Role role = new Role();
        role.setCompany(company);
        role.setName("Perfil " + tag);
        role.setCode(roleCode);
        role.setPermissions(new HashSet<>(permissions));
        em.persist(role);
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(new BCryptPasswordEncoder().encode(PASSWORD));
        user.setFirstName("Usuario");
        user.setLastName("Prueba");
        user.setActive(true);
        user.setCreatedBy(0L);
        user.setUpdatedBy(0L);
        em.persist(user);
        UserRole ur = new UserRole();
        ur.setUser(user);
        ur.setRole(role);
        ur.setCompany(company);
        ur.setCreatedBy(0L);
        ur.setUpdatedBy(0L);
        em.persist(ur);
        user.getUserRoles().add(ur);
    }

    private String login(String email, Long companyId) throws Exception {
        JsonNode step1 = json(post("/api/auth/login").servletPath("/api/auth/login"), Map.of("email", email, "password", PASSWORD), null);
        JsonNode step2 = json(post("/api/auth/select-company").servletPath("/api/auth/select-company"),
                Map.of("companyId", companyId), step1.path("preAuthToken").asString());
        return step2.path("token").asString();
    }

    private JsonNode json(MockHttpServletRequestBuilder req, Object body, String token) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        var res = mockMvc.perform(req.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(body)))
                .andReturn().getResponse();
        String text = res.getContentAsString(StandardCharsets.UTF_8);
        assertThat(res.getStatus()).as(text).isEqualTo(200);
        JsonNode node = objectMapper.readTree(text);
        return node.has("data") && node.has("success") ? node.get("data") : node;
    }

    private int status(MockHttpServletRequestBuilder req, String token) throws Exception {
        String url = req.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return mockMvc.perform(req.servletPath(url).header("Authorization", "Bearer " + token)).andReturn().getResponse().getStatus();
    }
}
