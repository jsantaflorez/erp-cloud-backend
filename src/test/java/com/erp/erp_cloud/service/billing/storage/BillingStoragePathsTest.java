package com.erp.erp_cloud.service.billing.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillingStoragePathsTest {

    @Test
    @DisplayName("Rutas de Storage: company/<empresa>/<ano>/<mes>/<documento>/<archivo> y solo de la empresa actual")
    void paths() {
        String p = BillingStoragePaths.document(7, 2026, 12, 55, "fv0900692653000260000000A.xml");
        assertThat(p).isEqualTo("company/7/2026/12/55/fv0900692653000260000000A.xml");
        BillingStoragePaths.requireOwned(7, p);
        assertThatThrownBy(() -> BillingStoragePaths.requireOwned(70, p)).hasMessageContaining("no pertenece");
        assertThatThrownBy(() -> BillingStoragePaths.requireOwned(7, "company/7/2026/12/55/../../8/x.xml")).hasMessageContaining("invalida");
        assertThatThrownBy(() -> BillingStoragePaths.requireOwned(7, "otra/7/x.xml")).hasMessageContaining("invalida");
        assertThatThrownBy(() -> BillingStoragePaths.document(7, 2026, 12, 55, "../x.xml")).hasMessageContaining("invalido");
        assertThatThrownBy(() -> BillingStoragePaths.document(7, 2026, 13, 55, "x.xml")).hasMessageContaining("Mes");
    }
}
