package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.DianOutcome;
import com.erp.erp_cloud.service.billing.dian.DianResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** FE: how a DIAN answer becomes the outcome of an attempt (and the document state). */
class DianOutcomeTest {

    static DianResponse r(String zipKey, Boolean valid, String code, List<String> errors) {
        return new DianResponse(200, zipKey, valid, code, null, null, errors, null, null, null, "<x/>");
    }

    @Test
    @DisplayName("Aceptado, rechazo con reglas, en proceso y envio al set con ZipKey")
    void basicOutcomes() {
        assertThat(DianBillingService.outcome(DianOperation.GET_STATUS, r(null, true, "00", List.of()))).isEqualTo(DianOutcome.ACCEPTED);
        assertThat(DianBillingService.outcome(DianOperation.GET_STATUS, r(null, false, "99", List.of("Regla: FAK61, Rechazo: ...")))).isEqualTo(DianOutcome.REJECTED);
        assertThat(DianBillingService.outcome(DianOperation.GET_STATUS, r(null, false, "66", List.of()))).isEqualTo(DianOutcome.IN_PROCESS);
        assertThat(DianBillingService.outcome(DianOperation.SEND_TEST_SET, r("zip-1", null, null, List.of()))).isEqualTo(DianOutcome.IN_PROCESS);
    }

    @Test
    @DisplayName("IsValid false sin reglas (p. ej. 'Set de prueba ... se encuentra Aceptado') no es un rechazo del documento")
    void refusalWithoutRulesIsAServiceError() {
        assertThat(DianBillingService.outcome(DianOperation.GET_STATUS, r(null, false, "2", List.of()))).isEqualTo(DianOutcome.SERVICE_ERROR);
        assertThat(DianBillingService.outcome(DianOperation.SEND_BILL, r(null, false, "2", List.of()))).isEqualTo(DianOutcome.SERVICE_ERROR);
    }
}
