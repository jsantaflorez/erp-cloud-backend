package com.erp.erp_cloud.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Bitacora general (2026-12-04): changes_json only carries clean business data. */
class AuditDiffTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static Map<String, Object> account(String name, boolean active) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", 7L);
        m.put("code", "110505");
        m.put("name", name);
        m.put("active", active);
        m.put("version", 3L);
        m.put("updatedAt", "2026-12-04T10:00:00");
        m.put("passwordHash", "$2a$10$x");
        return m;
    }

    @Test
    @DisplayName("Creación: guarda el estado nuevo sin campos técnicos")
    void creation() {
        Map<String, Object> out = AuditDiff.build(mapper, null, account("Caja", true));

        @SuppressWarnings("unchecked")
        Map<String, Object> after = (Map<String, Object>) out.get("after");
        assertThat(after).containsOnlyKeys("code", "name", "active");
    }

    @Test
    @DisplayName("Edición: solo los campos que cambiaron, con antes y después")
    void edition() {
        Map<String, Object> out = AuditDiff.build(mapper, account("Caja", true), account("Caja general", true));

        assertThat(out).containsOnlyKeys("changes");
        @SuppressWarnings("unchecked")
        Map<String, Object> changes = (Map<String, Object>) out.get("changes");
        assertThat(changes).containsOnlyKeys("name");
        assertThat(changes.get("name")).isEqualTo(Map.of("before", "Caja", "after", "Caja general"));
    }

    @Test
    @DisplayName("Edición sin cambios de negocio (solo versión o fecha técnica): no guarda nada")
    void editionWithoutBusinessChanges() {
        Map<String, Object> before = account("Caja", true);
        Map<String, Object> after = account("Caja", true);
        after.put("version", 4L);
        after.put("updatedAt", "2026-12-04T11:00:00");

        assertThat(AuditDiff.build(mapper, before, after)).isNull();
    }

    @Test
    @DisplayName("Anulación: guarda el estado anterior; listas anidadas sin ids ni nulos")
    void annulmentWithNestedLines() {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("documentNumber", "CE-15");
        entry.put("items", List.of(
                new LinkedHashMap<>(Map.of("id", 1L, "accountCode", "110505", "debit", 100)),
                new LinkedHashMap<>(Map.of("id", 2L, "accountCode", "220505", "credit", 100))));

        Map<String, Object> out = AuditDiff.build(mapper, entry, null);

        @SuppressWarnings("unchecked")
        Map<String, Object> before = (Map<String, Object>) out.get("before");
        assertThat(before.get("items")).isEqualTo(List.of(
                Map.of("accountCode", "110505", "debit", 100),
                Map.of("accountCode", "220505", "credit", 100)));
    }

    @Test
    @DisplayName("Nunca guarda contraseñas, tokens, hashes ni secretos")
    void neverSensitive() {
        assertThat(AuditDiff.isTechnical("password")).isTrue();
        assertThat(AuditDiff.isTechnical("preAuthToken")).isTrue();
        assertThat(AuditDiff.isTechnical("passwordHash")).isTrue();
        assertThat(AuditDiff.isTechnical("jwtSecret")).isTrue();
        assertThat(AuditDiff.isTechnical("name")).isFalse();
    }
}
