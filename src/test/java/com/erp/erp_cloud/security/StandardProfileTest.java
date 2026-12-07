package com.erp.erp_cloud.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Alta de empresas, paso 1: the standard matrix only uses known permissions and keeps the hierarchy. */
class StandardProfileTest {

    @Test
    @DisplayName("Todo permiso de la matriz existe en Perm y los administradores tienen todos")
    void matrixUsesKnownCodes() {
        for (StandardProfile p : StandardProfile.values()) {
            assertThat(Perm.ALL_CODES).containsAll(p.permissionCodes());
            assertThat(p.permissionCodes()).doesNotHaveDuplicates();
        }
        assertThat(StandardProfile.COMPANY_ADMIN.permissionCodes()).containsExactlyInAnyOrderElementsOf(Perm.ALL_CODES);
    }

    @Test
    @DisplayName("Jerarquía: Digitador nunca edita ni anula; Contador sí; Consulta solo lee")
    void hierarchy() {
        assertThat(StandardProfile.DIGITADOR.permissionCodes())
                .doesNotContain(Perm.C_JOURNAL_ENTRY_UPDATE, Perm.C_JOURNAL_ENTRY_ANNUL)
                .contains(Perm.C_JOURNAL_ENTRY_CREATE, Perm.C_THIRD_PARTY_CREATE);
        assertThat(StandardProfile.ACCOUNTANT.permissionCodes())
                .contains(Perm.C_JOURNAL_ENTRY_UPDATE, Perm.C_JOURNAL_ENTRY_ANNUL);
        assertThat(StandardProfile.VIEWER.permissionCodes())
                .allMatch(c -> c.endsWith("_READ") || c.equals(Perm.C_REPORT_VIEW));
    }
}
