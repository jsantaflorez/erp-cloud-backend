package com.erp.erp_cloud.security;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B2 (auditoría F1-27, 2026-11-26): ningún endpoint de /api/v1 puede quedar sin
 * permiso declarado. Antes una regla central de "roles que escriben" protegía
 * por defecto; ahora cada endpoint declara su permiso (security/Perm) y esta
 * prueba es la que impide que uno nuevo quede abierto por olvido.
 *
 * Además: los permisos usados existen en el catálogo de V10 y se asignan al
 * perfil Administrador, y "cualquier usuario de la empresa" solo se permite en
 * una lista explícita de endpoints que no tocan datos contables.
 */
class EndpointPermissionCoverageTest {

    /** Endpoints open to any user with a role in the company (they change no accounting data). */
    private static final Set<String> ANY_COMPANY_USER_ALLOWED = Set.of(
            "CityController#listAll",
            "CompanyController#getCurrentCompany",
            "UserSessionController#listMyCompanies",
            "UserSessionController#switchCompany",
            "UserSessionController#myPermissions");

    private static final Set<RequestMethod> WRITE_METHODS =
            Set.of(RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

    private static final List<Endpoint> endpoints = new ArrayList<>();

    record Endpoint(String id, String path, Set<RequestMethod> methods, String preAuthorize) {}

    @BeforeAll
    static void scanControllers() throws Exception {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (BeanDefinition bd : scanner.findCandidateComponents("com.erp.erp_cloud")) {
            Class<?> type = Class.forName(bd.getBeanClassName());
            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(type, RequestMapping.class);
            String base = classMapping != null && classMapping.path().length > 0 ? classMapping.path()[0] : "";
            PreAuthorize classRule = AnnotatedElementUtils.findMergedAnnotation(type, PreAuthorize.class);
            for (Method m : type.getDeclaredMethods()) {
                RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(m, RequestMapping.class);
                if (mapping == null) continue;
                String sub = mapping.path().length > 0 ? mapping.path()[0] : "";
                PreAuthorize methodRule = AnnotatedElementUtils.findMergedAnnotation(m, PreAuthorize.class);
                PreAuthorize effective = methodRule != null ? methodRule : classRule;
                endpoints.add(new Endpoint(type.getSimpleName() + "#" + m.getName(), base + sub,
                        new HashSet<>(Arrays.asList(mapping.method())),
                        effective == null ? null : effective.value()));
            }
        }
    }

    private static List<Endpoint> apiEndpoints() {
        return endpoints.stream().filter(e -> e.path().startsWith("/api/v1")).toList();
    }

    private static Set<String> permExpressions() throws IllegalAccessException {
        Set<String> out = new HashSet<>();
        for (Field f : Perm.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == String.class && !f.getName().startsWith("C_")
                    && !f.getName().equals("ANY_COMPANY_USER")
                    && !f.getName().equals("PLATFORM_ADMIN")) { // V26: not a catalog permission
                out.add((String) f.get(null));
            }
        }
        return out;
    }

    @Test
    @DisplayName("El escaneo encuentra los controladores (si no, la prueba no probaría nada)")
    void scannerFindsControllers() {
        assertThat(apiEndpoints()).hasSizeGreaterThan(80);
    }

    @Test
    @DisplayName("Todo endpoint de /api/v1 declara un permiso de Perm")
    void everyEndpointDeclaresAPermission() throws Exception {
        Set<String> allowed = permExpressions();
        allowed.add(Perm.ANY_COMPANY_USER);
        allowed.add(Perm.PLATFORM_ADMIN);
        List<String> missing = apiEndpoints().stream()
                .filter(e -> e.preAuthorize() == null || !allowed.contains(e.preAuthorize()))
                .map(e -> e.id() + " " + e.path() + " -> " + e.preAuthorize())
                .toList();
        assertThat(missing).as("Endpoints sin permiso declarado (o con una regla fuera de Perm)").isEmpty();
    }

    @Test
    @DisplayName("'Cualquier usuario de la empresa' solo en la lista explícita")
    void anyCompanyUserOnlyWhereAllowed() {
        List<String> unexpected = apiEndpoints().stream()
                .filter(e -> Perm.ANY_COMPANY_USER.equals(e.preAuthorize()))
                .map(Endpoint::id)
                .filter(id -> !ANY_COMPANY_USER_ALLOWED.contains(id))
                .toList();
        assertThat(unexpected).isEmpty();
    }

    @Test
    @DisplayName("Ninguna escritura queda protegida solo con un permiso de consulta")
    void writesNeverUseAReadPermission() {
        Set<String> readOnly = Set.of(Perm.JOURNAL_ENTRY_READ, Perm.ACCOUNT_PLAN_READ, Perm.MASTER_DATA_READ, Perm.REPORT_VIEW);
        List<String> wrong = apiEndpoints().stream()
                .filter(e -> e.methods().stream().anyMatch(WRITE_METHODS::contains))
                .filter(e -> readOnly.contains(e.preAuthorize()))
                .map(e -> e.id() + " -> " + e.preAuthorize())
                .toList();
        assertThat(wrong).isEmpty();
    }

    @Test
    @DisplayName("Puntos sensibles: editar, anular, cerrar, reabrir, importar y usuarios con su permiso propio")
    void sensitiveActionsKeepTheirPermission() {
        assertThat(rule("JournalEntryController#update")).isEqualTo(Perm.JOURNAL_ENTRY_UPDATE);
        assertThat(rule("JournalEntryController#annul")).isEqualTo(Perm.JOURNAL_ENTRY_ANNUL);
        assertThat(rule("JournalEntryController#create")).isEqualTo(Perm.JOURNAL_ENTRY_CREATE);
        assertThat(rule("AccountingPeriodController#closePeriod")).isEqualTo(Perm.PERIOD_CLOSE);
        assertThat(rule("AccountingPeriodController#reopenPeriod")).isEqualTo(Perm.PERIOD_REOPEN);
        assertThat(rule("ChartOfAccountController#reset")).isEqualTo(Perm.COA_RESET);
        assertThat(rule("ThirdPartyController#importSiewin")).isEqualTo(Perm.IMPORT_RUN);
        assertThat(rule("DocumentTypeController#resetConsecutive")).isEqualTo(Perm.DOCUMENT_TYPE_RESET);
        assertThat(rule("UserManagementController#create")).isEqualTo(Perm.USER_ADMIN);
    }

    @Test
    @DisplayName("V10 crea cada permiso de Perm y se lo asigna al Administrador; expresiones y códigos coinciden")
    void migrationCatalogMatchesPerm() throws Exception {
        String sql;
        try (var in = getClass().getClassLoader().getResourceAsStream("db/migration/V10__permissions_matrix.sql")) {
            assertThat(in).as("V10__permissions_matrix.sql en el classpath").isNotNull();
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String catalog = sql.substring(sql.indexOf("INSERT INTO permissions"), sql.indexOf("WHERE NOT EXISTS"));
        String adminBlock = sql.substring(sql.indexOf("r.code IN ('SYS_ADMIN', 'COMPANY_ADMIN') AND p.code IN"),
                sql.indexOf("r.code = 'ACCOUNTANT' AND p.code IN"));
        // Permissions added after V10, each in its own migration that creates
        // the permission and grants it to the Administrador (COMPANY_ADMIN;
        // V33 grants it only to COMPANY_ADMIN, SYS_ADMIN was retired in V27).
        for (String later : List.of("db/migration/V18__audit_view_permission.sql",
                "db/migration/V24__standard_profiles_digitador.sql",
                "db/migration/V33__invoice_permissions.sql")) {
            try (var in = getClass().getClassLoader().getResourceAsStream(later)) {
                assertThat(in).as(later + " en el classpath").isNotNull();
                String laterSql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                assertThat(laterSql).contains("'COMPANY_ADMIN'");
                catalog += laterSql.substring(laterSql.indexOf("INSERT INTO permissions"), laterSql.indexOf("WHERE NOT EXISTS"));
                adminBlock += laterSql.substring(laterSql.indexOf("JOIN permissions p ON"), laterSql.indexOf("WHERE r.code"));
            }
        }
        for (String code : Perm.ALL_CODES) {
            assertThat(catalog).as("catálogo V10: " + code).contains("'" + code + "'");
            assertThat(adminBlock).as("Administrador: " + code).contains("'" + code + "'");
        }
        Set<String> expressions = permExpressions();
        assertThat(expressions).hasSize(Perm.ALL_CODES.size());
        for (String code : Perm.ALL_CODES) {
            assertThat(expressions).contains("hasAuthority('PERM_" + code + "')");
        }
    }

    private static String rule(String id) {
        return apiEndpoints().stream().filter(e -> e.id().equals(id)).findFirst()
                .map(Endpoint::preAuthorize).orElse("NOT FOUND: " + id);
    }
}
