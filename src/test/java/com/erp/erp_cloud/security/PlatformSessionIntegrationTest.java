package com.erp.erp_cloud.security;

import com.erp.erp_cloud.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Plataforma (2026-12-07): the platform session (no company). A platform
 * administrator with NO company signs in, reaches /api/v1/platform/** and is
 * refused (401/403) on every other GET under /api/v1; a user without the flag
 * cannot open a platform session at all.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "app.security.rate-limit.enabled=false")
class PlatformSessionIntegrationTest {

    private static final String PASSWORD = "Plataforma2026!";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private EntityManager em;
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    private final String suffix = UUID.randomUUID().toString().substring(0, 8);

    @Test
    @DisplayName("Sesión de plataforma sin empresa: solo /api/v1/platform/**, todo lo demás 401/403")
    void platformSessionOnlyReachesPlatform() throws Exception {
        String email = "plataforma.sola." + suffix + "@prueba.zoru";
        user(email, true);

        JsonNode step1 = data(send(false, "/api/auth/login", Map.of("email", email, "password", PASSWORD), null), 200);
        assertThat(step1.path("platformAdmin").asBoolean()).isTrue();
        assertThat(step1.path("companies")).isEmpty();

        JsonNode session = data(send(false, "/api/auth/select-platform", Map.of(),
                step1.path("preAuthToken").asString()), 200);
        assertThat(session.path("companyId").isNull() || session.path("companyId").isMissingNode()).isTrue();
        String token = session.path("token").asString();

        assertThat(send(true, "/api/v1/platform/companies", null, token).getStatus()).isEqualTo(200);
        assertThat(send(true, "/api/v1/platform/companies/cities", null, token).getStatus()).isEqualTo(200);

        List<String> leaks = new ArrayList<>();
        int checked = 0;
        for (String template : getEndpoints()) {
            if (template.startsWith("/api/v1/platform/")) continue;
            String url = template.replaceAll("\\{[^}/]+}", "1");
            int status = send(true, url, null, token).getStatus();
            if (status != 401 && status != 403) leaks.add(url + " -> " + status);
            checked++;
        }
        assertThat(leaks).as("GET que la sesión de plataforma no debería alcanzar").isEmpty();
        // Only that the scan found the API (67 distinct GET patterns on 2026-12-07).
        assertThat(checked).isGreaterThan(50);
    }

    @Test
    @DisplayName("Un usuario sin la marca no puede abrir la sesión de plataforma")
    void userWithoutFlagCannotOpenPlatform() throws Exception {
        String email = "sin.marca." + suffix + "@prueba.zoru";
        user(email, false);
        // No company and no flag: step 1 already refuses.
        MockHttpServletResponse res = send(false, "/api/auth/login", Map.of("email", email, "password", PASSWORD), null);
        assertThat(res.getStatus()).isEqualTo(400);
        assertThat(res.getContentAsString(StandardCharsets.UTF_8)).contains("NO_ACTIVE_COMPANIES");
    }

    // ───────────────────────────── helpers ─────────────────────────────

    private void user(String email, boolean platformAdmin) {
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
        em.flush();
    }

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

    private MockHttpServletResponse send(boolean isGet, String url, Object body, String token) throws Exception {
        MockHttpServletRequestBuilder r = (isGet ? get(url) : post(url))
                .servletPath(url).contentType(MediaType.APPLICATION_JSON);
        if (body != null) r = r.content(objectMapper.writeValueAsString(body));
        if (token != null) r = r.header("Authorization", "Bearer " + token);
        return mockMvc.perform(r).andReturn().getResponse();
    }

    private JsonNode data(MockHttpServletResponse res, int expected) throws Exception {
        String text = res.getContentAsString(StandardCharsets.UTF_8);
        assertThat(res.getStatus()).as(text).isEqualTo(expected);
        return objectMapper.readTree(text).path("data");
    }
}
