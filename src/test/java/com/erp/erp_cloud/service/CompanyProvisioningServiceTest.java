package com.erp.erp_cloud.service;

import com.erp.erp_cloud.exception.InvalidOperationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Alta de empresas paso 2: company identifier rules and the basic document types. */
class CompanyProvisioningServiceTest {

    @Test
    @DisplayName("El identificador se deriva de la razón social: minúsculas, sin tildes, con guiones")
    void tenantIdFromLegalName() {
        assertThat(CompanyProvisioningService.tenantIdFor(null, "Distribuidora Ñandú & Cía S.A.S."))
                .isEqualTo("distribuidora-nandu-cia-s-a-s");
        assertThat(CompanyProvisioningService.tenantIdFor("  UIC Navarra ", "x")).isEqualTo("uic-navarra");
    }

    @Test
    @DisplayName("Un identificador de menos de 3 caracteres se rechaza")
    void tenantIdTooShort() {
        assertThatThrownBy(() -> CompanyProvisioningService.tenantIdFor("@!", "x"))
                .isInstanceOf(InvalidOperationException.class)
                .hasMessageContaining("at least 3");
    }

    @Test
    @DisplayName("Tipos de documento básicos: CE, RC, NC, CC y FV")
    void basicDocumentTypes() {
        assertThat(CompanyProvisioningService.BASIC_DOCUMENT_TYPES).extracting(a -> a[0])
                .containsExactly("CE", "RC", "NC", "CC", "FV");
    }
}
