package com.erp.erp_cloud.security;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.Permission;
import com.erp.erp_cloud.entity.Role;
import com.erp.erp_cloud.entity.User;
import com.erp.erp_cloud.entity.UserRole;
import com.erp.erp_cloud.enums.TaxRegime;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * B3 (auditoría F1-11, 2026-11-28): prueba de aislamiento entre compañías,
 * de extremo a extremo, contra MySQL real.
 *
 * Crea dos compañías, A y B. En B registra, por la API y como su
 * administrador, datos marcados con {@value #MARKER}: plan de cuentas,
 * tercero (NIT {@value #B_NIT}), centro de costo, tipo de documento, impuesto
 * y un documento contable. Luego entra como administrador de A (login real en
 * dos pasos) y recorre TODOS los GET de /api/v1 -- la lista se obtiene del
 * propio Spring, así un endpoint nuevo entra solo --, una vez con parámetros
 * normales y otra "hostil" (ids, NIT y textos de B en la ruta y en los
 * parámetros). Ninguna respuesta puede contener datos de B.
 *
 * Control: como B, el mismo marcador SÍ aparece (si no, la prueba no
 * probaría nada).
 *
 * Todo corre en una transacción que se deshace al terminar: la base local no
 * queda con datos de prueba. Excluido a propósito: /api/v1/users/lookup
 * responde si un correo existe en el sistema (hallazgo F1-28, pendiente);
 * por eso el usuario de B no lleva el marcador en su nombre.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.security.rate-limit.enabled=false")
class TenantIsolationIntegrationTest {

    static final String MARKER = "ZZB3SECRET";
    static final String B_NIT = "900999111";
    private static final String PASSWORD = "Aislamiento2026!";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired private JdbcTemplate jdbc;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final LocalDate today = LocalDate.now();

    private Long cityId;
    private String emailA;
    private String emailB;
    private Long companyBId;
    /** Ids of B's records by kind (account, thirdParty, costCenter, documentType, tax, entry). */
    private final Map<String, Long> bIds = new HashMap<>();
    private String bEntryNumber;

    // ───────────────────────────── setup ─────────────────────────────

    @BeforeEach
    void seedTwoCompanies() throws Exception {
        City city = em.createQuery("SELECT c FROM City c ORDER BY c.id", City.class).setMaxResults(1).getSingleResult();
        cityId = city.getId();
        List<Permission> all = em.createQuery("SELECT p FROM Permission p", Permission.class).getResultList();

        emailA = "aislamiento.a." + suffix + "@prueba.zoru";
        emailB = "aislamiento.b." + suffix + "@prueba.zoru";
        Company a = company("EMPRESA A AISLAMIENTO " + suffix, "800111" + Math.abs(suffix.hashCode() % 1000), city);
        Company b = company(MARKER + " EMPRESA B " + suffix, B_NIT, city);
        companyBId = b.getId();
        adminOf(a, emailA, "Usuario A", all);
        adminOf(b, emailB, "Usuario B", all);
        em.flush();

        String tokenB = login(emailB, b.getId());
        seedCompanyB(tokenB);
        em.flush();
    }

    private Company company(String legalName, String taxId, City city) {
        Company c = new Company();
        c.setLegalName(legalName);
        c.setTaxId(taxId);
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(city);
        c.setEmail("contacto." + suffix + "@prueba.zoru");
        c.setTenantId("b3-" + taxId + "-" + suffix);
        c.setActive(true);
        em.persist(c);
        return c;
    }

    private void adminOf(Company company, String email, String firstName, List<Permission> permissions) {
        Role role = new Role();
        role.setCompany(company);
        role.setName("Administrador " + suffix + " " + company.getId());
        role.setCode("COMPANY_ADMIN");
        role.setPermissions(new HashSet<>(permissions));
        em.persist(role);

        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(new BCryptPasswordEncoder().encode(PASSWORD));
        user.setFirstName(firstName);
        user.setLastName("Prueba");
        user.setActive(true);
        // users.created_by is NOT NULL and the seed runs without a logged-in
        // user (the auditor is empty): 0 = created by this test.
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

    /** Two-step login (B1): password, then the company. Returns the access token. */
    private String login(String email, Long companyId) throws Exception {
        JsonNode step1 = call(postReq("/api/auth/login"), Map.of("email", email, "password", PASSWORD), null, 200);
        String pre = step1.path("preAuthToken").asText();
        JsonNode step2 = call(postReq("/api/auth/select-company"), Map.of("companyId", companyId), pre, 200);
        assertThat(step2.path("companyId").asLong()).isEqualTo(companyId);
        return step2.path("token").asText();
    }

    private void seedCompanyB(String token) throws Exception {
        Long l1 = account(token, "1", MARKER + " ACTIVO", false, null);
        Long l2 = account(token, "11", MARKER + " DISPONIBLE", false, l1);
        Long l4 = account(token, "1105", MARKER + " CAJA", false, l2);
        Long caja = account(token, "110505", MARKER + " CAJA GENERAL", true, l4);
        Long menor = account(token, "110510", MARKER + " CAJA MENOR", true, l4);
        Long otra = account(token, "110515", MARKER + " CAJA OTRA", true, l4);
        bIds.put("account", caja);

        Map<String, Object> tp = new LinkedHashMap<>();
        tp.put("documentNumber", B_NIT);
        tp.put("documentType", "NIT");
        tp.put("taxRegime", "VAT_REGISTERED");
        tp.put("personType", "JURIDICA");
        tp.put("businessName", MARKER + " TERCERO SAS");
        tp.put("cityId", cityId);
        bIds.put("thirdParty", call(postReq("/api/v1/third-parties"), tp, token, 201, 200).path("id").asLong());

        Map<String, Object> cc = new LinkedHashMap<>();
        cc.put("code", "ZB01");
        cc.put("name", MARKER + " CENTRO");
        cc.put("allowsMovement", true);
        cc.put("active", true);
        bIds.put("costCenter", data(call(postReq("/api/v1/cost-centers"), cc, token, 201, 200)).path("id").asLong());

        Map<String, Object> dt = new LinkedHashMap<>();
        dt.put("code", "ZB");
        dt.put("name", MARKER + " TIPO");
        dt.put("prefix", "ZB");
        dt.put("isAccounting", true);
        bIds.put("documentType", data(call(postReq("/api/v1/document-types"), dt, token, 201, 200)).path("id").asLong());

        Map<String, Object> tax = new LinkedHashMap<>();
        tax.put("code", "ZB3");
        tax.put("name", MARKER + " IVA");
        tax.put("type", "IVA");
        tax.put("category", "IVA");
        tax.put("rate", 19);
        tax.put("requiresBase", true);
        tax.put("minimumBase", 0);
        tax.put("sign", "D");
        tax.put("accountId", menor);
        tax.put("active", true);
        bIds.put("tax", data(call(postReq("/api/v1/taxes"), tax, token, 201, 200)).path("id").asLong());

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("entryDate", today.toString());
        entry.put("documentTypeId", bIds.get("documentType"));
        entry.put("description", MARKER + " DOCUMENTO");
        entry.put("items", List.of(
                Map.of("accountId", caja, "debit", 100, "credit", 0, "description", MARKER + " LINEA"),
                Map.of("accountId", otra, "debit", 0, "credit", 100, "description", MARKER + " LINEA 2")));
        JsonNode created = data(call(postReq("/api/v1/journal-entries"), entry, token, 201, 200));
        bIds.put("entry", created.path("id").asLong());
        bEntryNumber = created.path("documentNumber").asText();
        assertThat(bEntryNumber).isNotBlank();
    }

    private Long account(String token, String code, String name, boolean posting, Long parentId) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("nature", "D");
        body.put("accountClass", "ASSET");
        body.put("accountCategory", "CASH_AND_EQUIVALENTS");
        body.put("financialStatement", "BALANCE_SHEET");
        body.put("postingAccount", posting);
        body.put("requiresThirdParty", false);
        body.put("requiresCostCenter", false);
        body.put("active", true);
        if (parentId != null) body.put("parentId", parentId);
        return data(call(postReq("/api/v1/chart-of-accounts"), body, token, 201, 200)).path("id").asLong();
    }

    // ───────────────────────────── tests ─────────────────────────────

    @Test
    @DisplayName("Control: como B, sus datos marcados SÍ aparecen (la marca se detecta)")
    void companyBSeesItsOwnData() throws Exception {
        String tokenB = login(emailB, companyBId);
        String body = getBody("/api/v1/journal-entries?size=50", tokenB);
        assertThat(body).contains(MARKER);
        assertThat(getBody("/api/v1/third-parties/lookup?q=" + B_NIT, tokenB)).contains(B_NIT);
    }

    @Test
    @DisplayName("Como A, ningún GET de /api/v1 devuelve datos de B (parámetros normales y hostiles)")
    void companyANeverSeesCompanyB() throws Exception {
        Long companyAId = em.createQuery("SELECT u.company.id FROM UserRole u WHERE u.user.email = :e", Long.class)
                .setParameter("e", emailA).getSingleResult();
        String tokenA = login(emailA, companyAId);

        List<String> leaks = new ArrayList<>();
        Set<String> statuses = new TreeSet<>();
        int checked = 0;
        for (String template : getEndpoints()) {
            for (boolean hostile : new boolean[]{false, true}) {
                String url = buildUrl(template, hostile);
                MockHttpServletResponse res = mockMvc.perform(withAuth(getReq(url), tokenA)).andReturn().getResponse();
                checked++;
                statuses.add(res.getStatus() + "");
                String type = res.getContentType() == null ? "" : res.getContentType();
                if (type.contains("pdf") || type.contains("zip") || type.contains("octet-stream")) continue;
                String body = res.getContentAsString(StandardCharsets.UTF_8);
                for (String secret : secrets()) {
                    // Un valor que la propia petición envió (filtro, número buscado) puede
                    // volver como eco del filtro; eso no es fuga. Los nombres de B nunca se
                    // envían, así que siempre se revisan.
                    if (url.contains(secret)) continue;
                    if (body.contains(secret)) {
                        leaks.add(url + " -> " + res.getStatus() + " contiene '" + secret + "'");
                    }
                }
            }
        }
        assertThat(checked).as("GET recorridos").isGreaterThan(80);
        assertThat(leaks).as("Respuestas de A con datos de B (status vistos: " + statuses + ")").isEmpty();
    }

    @Test
    @DisplayName("B4: la base rechaza referencias a datos de otra compañía (FKs compuestas, V11 y V12)")
    void databaseRejectsCrossCompanyReferences() throws Exception {
        Long companyAId = em.createQuery("SELECT u.company.id FROM UserRole u WHERE u.user.email = :e", Long.class)
                .setParameter("e", emailA).getSingleResult();
        String tokenA = login(emailA, companyAId);
        Long accountA = account(tokenA, "1", "ACTIVO A", false, null);
        Map<String, Object> cc = new LinkedHashMap<>();
        cc.put("code", "ZA01");
        cc.put("name", "CENTRO A");
        cc.put("allowsMovement", true);
        cc.put("active", true);
        Long costCenterA = data(call(postReq("/api/v1/cost-centers"), cc, tokenA, 201, 200)).path("id").asLong();
        Long roleA = em.createQuery("SELECT u.role.id FROM UserRole u WHERE u.user.email = :e", Long.class)
                .setParameter("e", emailA).getSingleResult();
        em.flush();

        // Control: dentro de la misma compañía la base acepta el cambio.
        assertThat(jdbc.update("UPDATE document_types SET default_account_id = ? WHERE id = ?",
                bIds.get("account"), bIds.get("documentType"))).isEqualTo(1);

        // Cada registro de B apuntando a un dato de A debe ser rechazado por la base.
        Object[][] cross = {
                {"UPDATE taxes SET account_id = ? WHERE id = ?", accountA, bIds.get("tax")},
                {"UPDATE chart_of_accounts SET parent_id = ? WHERE id = ?", accountA, bIds.get("account")},
                {"UPDATE document_types SET default_account_id = ? WHERE id = ?", accountA, bIds.get("documentType")},
                {"UPDATE third_parties SET cost_center_id = ? WHERE id = ?", costCenterA, bIds.get("thirdParty")},
                {"UPDATE t_companies SET default_gain_account_id = ? WHERE company_id = ?", accountA, companyBId},
                {"UPDATE user_roles SET role_id = ? WHERE company_id = ?", roleA, companyBId},
        };
        for (Object[] c : cross) {
            assertThatThrownBy(() -> jdbc.update((String) c[0], c[1], c[2]))
                    .as((String) c[0])
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private Set<String> secrets() {
        Set<String> s = new LinkedHashSet<>();
        // Nombres completos de B: nunca viajan en la URL, delatan cualquier fuga real.
        for (String n : List.of(" EMPRESA B", " ACTIVO", " DISPONIBLE", " CAJA", " TERCERO SAS",
                " CENTRO", " TIPO", " IVA", " DOCUMENTO", " LINEA")) {
            s.add(MARKER + n);
        }
        s.add(MARKER);
        s.add(B_NIT);
        s.add(bEntryNumber);
        return s;
    }

    /** Every GET mapping under /api/v1, as registered in Spring (new endpoints enter on their own). */
    private Set<String> getEndpoints() {
        Set<String> out = new TreeSet<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : handlerMapping.getHandlerMethods().entrySet()) {
            RequestMappingInfo info = e.getKey();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            if (!methods.isEmpty() && !methods.contains(RequestMethod.GET)) continue;
            for (String pattern : info.getPatternValues()) {
                if (pattern.startsWith("/api/v1/")) out.add(pattern);
            }
        }
        return out;
    }

    private static final Pattern VAR = Pattern.compile("\\{([^}/]+)}");

    /** Fills path variables with B's ids/values and adds query parameters. */
    private String buildUrl(String template, boolean hostile) {
        Matcher m = VAR.matcher(template);
        StringBuilder path = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(path, Matcher.quoteReplacement(pathValue(template, m.group(1))));
        }
        m.appendTail(path);

        Map<String, String> q = new LinkedHashMap<>();
        q.put("startDate", today.withDayOfYear(1).toString());
        q.put("endDate", today.toString());
        q.put("asOfDate", today.toString());
        q.put("taxYear", String.valueOf(today.getYear()));
        q.put("taxType", "IVA");
        q.put("size", "200");
        if (hostile) {
            q.put("thirdPartyDocument", B_NIT);
            q.put("q", MARKER);
            q.put("search", MARKER);
            q.put("searchTerm", MARKER);
            q.put("ids", bIds.get("account") + "," + bIds.get("thirdParty"));
            q.put("prefixOf", "110505");
            q.put("startCode", "1");
            q.put("endCode", "9");
            q.put("documentTypeId", String.valueOf(bIds.get("documentType")));
            q.put("costCenterCode", "ZB01");
            q.put("activeOnly", "false");
            q.put("postingOnly", "false");
        }
        StringBuilder url = new StringBuilder(path);
        url.append(path.indexOf("?") >= 0 ? "&" : "?");
        q.forEach((k, v) -> url.append(k).append('=').append(v).append('&'));
        return url.substring(0, url.length() - 1);
    }

    private String pathValue(String template, String var) {
        switch (var) {
            case "year": return String.valueOf(today.getYear());
            case "month": return String.valueOf(today.getMonthValue());
            case "level": return "4";
            case "code": return "110505";
            case "documentNumber": return bEntryNumber;
            case "templateKey": return "WITHHOLDING_CERTIFICATE";
            default:
                String kind = template.contains("/chart-of-accounts") ? "account"
                        : template.contains("/third-parties") ? "thirdParty"
                        : template.contains("/cost-centers") ? "costCenter"
                        : template.contains("/document-types") ? "documentType"
                        : template.contains("/taxes") ? "tax"
                        : "entry";
                return String.valueOf(bIds.get(kind));
        }
    }

    // MockMvc leaves servletPath empty; the real server (DispatcherServlet on
    // "/") sets it to the request path, and JwtAuthenticationFilter /
    // TenantFilter decide which paths they skip by servletPath. Without this,
    // /api/auth/** would go through TenantFilter and be rejected.
    private static MockHttpServletRequestBuilder getReq(String url) {
        return get(url).servletPath(pathOf(url));
    }

    private static MockHttpServletRequestBuilder postReq(String url) {
        return post(url).servletPath(pathOf(url));
    }

    private static String pathOf(String url) {
        int q = url.indexOf('?');
        return q < 0 ? url : url.substring(0, q);
    }

    private MockHttpServletRequestBuilder withAuth(MockHttpServletRequestBuilder req, String token) {
        return token == null ? req : req.header("Authorization", "Bearer " + token);
    }

    private String getBody(String url, String token) throws Exception {
        MockHttpServletResponse res = mockMvc.perform(withAuth(getReq(url), token)).andReturn().getResponse();
        assertThat(res.getStatus()).as(url).isEqualTo(200);
        return res.getContentAsString(StandardCharsets.UTF_8);
    }

    /** POST with JSON body; asserts the status is one of {@code okStatuses}; returns the parsed body's "data" if wrapped. */
    private JsonNode call(MockHttpServletRequestBuilder req, Object body, String token, int... okStatuses) throws Exception {
        MockHttpServletResponse res = mockMvc.perform(withAuth(req, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn().getResponse();
        String text = res.getContentAsString(StandardCharsets.UTF_8);
        boolean ok = false;
        for (int s : okStatuses) ok |= res.getStatus() == s;
        assertThat(ok).as("Siembra falló: " + res.getStatus() + " " + text).isTrue();
        JsonNode node = objectMapper.readTree(text);
        return node.has("data") && node.has("success") ? node.get("data") : node;
    }

    /** Some controllers wrap in ApiResponse (already unwrapped by call), others return the DTO directly. */
    private static JsonNode data(JsonNode node) {
        return node;
    }
}
