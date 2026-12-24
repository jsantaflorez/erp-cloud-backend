package com.erp.erp_cloud.service.billing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class SalesDocumentPdfServiceTest {

    @Test
    @DisplayName("Valores en formato colombiano: punto de miles y coma decimal")
    void colombianMoney() {
        assertThat(SalesDocumentPdfService.money(new BigDecimal("1234567.5"))).isEqualTo("$ 1.234.567,50");
        assertThat(SalesDocumentPdfService.qty(new BigDecimal("19.0000"))).isEqualTo("19");
        assertThat(SalesDocumentPdfService.qty(new BigDecimal("2.500000"))).isEqualTo("2,5");
    }

    @Test
    @DisplayName("El QR se genera como imagen PNG embebida (data URI)")
    void qrIsInlinePng() {
        String uri = SalesDocumentPdfService.qrDataUri("NumFac=SETP990000001\nCUFE=abc");
        assertThat(uri).startsWith("data:image/png;base64,");
        assertThat(uri.length()).isGreaterThan(500);
    }
}
