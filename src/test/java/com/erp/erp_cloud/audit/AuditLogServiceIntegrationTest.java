package com.erp.erp_cloud.audit;

import com.erp.erp_cloud.security.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Bitacora general (2026-12-04): rows really land in audit_logs, with a clean diff. */
@Tag("integration")
@SpringBootTest
class AuditLogServiceIntegrationTest {

    @Autowired private AuditLogService service;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private AuditLogQueryService queryService;

    private final String marker = "test-" + UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        TenantContext.clear();
        // Test-only cleanup of the rows this test wrote (main code can never do this).
        jdbc.update("DELETE FROM audit_logs WHERE entity_id = ?", marker);
    }

    @Test
    @Transactional
    @DisplayName("record() escribe en la transacción del llamador, con solo los campos que cambiaron")
    void recordWritesCleanDiff() {
        TenantContext.setCurrentTenant(4L);
        service.record(AuditEvent.of(AuditAction.UPDATE, AuditEntity.CHART_OF_ACCOUNTS, marker, "110505 Caja")
                .withBefore(Map.of("name", "Caja", "version", 1))
                .withAfter(Map.of("name", "Caja general", "version", 2)));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT company_id, action, entity_type, entity_label, CAST(changes_json AS CHAR) AS changes "
                        + "FROM audit_logs WHERE entity_id = ?", marker);
        assertThat(row.get("company_id")).isEqualTo(4L);
        assertThat(row.get("action")).isEqualTo("UPDATE");
        assertThat(row.get("entity_type")).isEqualTo("CHART_OF_ACCOUNTS");
        assertThat(row.get("entity_label")).isEqualTo("110505 Caja");
        assertThat((String) row.get("changes")).contains("Caja general").doesNotContain("version");
    }

    @Test
    @Transactional
    @DisplayName("El reporte encuentra el registro en hora Colombia, solo para su empresa")
    void reportFindsTheRowOnlyForItsCompany() {
        TenantContext.setCurrentTenant(4L);
        service.record(AuditEvent.of(AuditAction.UPDATE, AuditEntity.TAX, marker, "Etiqueta " + marker)
                .withBefore(Map.of("rate", 15)).withAfter(Map.of("rate", 19)));
        java.time.LocalDate today = java.time.LocalDate.now(AuditLogQueryService.COLOMBIA);

        AuditLogPageDTO page = queryService.search(today.minusDays(1), today, null, "UPDATE", "TAX", marker, 0, 50);
        assertThat(page.total()).isEqualTo(1);
        AuditLogEntryDTO row = page.items().get(0);
        assertThat(row.entityLabel()).isEqualTo("Etiqueta " + marker);
        assertThat(row.occurredAt().getOffset()).isEqualTo(java.time.ZoneOffset.ofHours(-5));
        assertThat(row.changesJson()).contains("19");

        TenantContext.setCurrentTenant(999_999L);
        assertThat(queryService.search(today.minusDays(1), today, null, null, null, marker, 0, 50).total()).isZero();
    }

    @Test
    @DisplayName("recordIndependently() queda guardado aunque el llamador falle (login fallido)")
    void recordIndependentlySurvivesRollback() {
        try {
            failingOperation();
        } catch (IllegalStateException expected) {
            // the caller's transaction rolled back
        }
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE entity_id = ?", Integer.class, marker);
        assertThat(rows).isEqualTo(1);
    }

    /** Stands for a login whose request ends in an exception (its transaction rolls back). */
    void failingOperation() {
        service.recordIndependently(
                AuditEvent.of(AuditAction.LOGIN_FAILURE, AuditEntity.SESSION, marker, "alguien@prueba.zoru"),
                null, "alguien@prueba.zoru");
        throw new IllegalStateException("bad password");
    }
}
