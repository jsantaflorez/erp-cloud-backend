package com.erp.erp_cloud.service.billing.dian;

import com.erp.erp_cloud.enums.SalesDocumentKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DianFileNamesTest {

    @Test
    @DisplayName("Nombres del Anexo 1.9: NIT a 10 digitos, 000 software propio, ano y consecutivo hexadecimal")
    void names() {
        // Annex example: 11th invoice of NIT 800197268, software propio, 2019 (11 = B in hexadecimal).
        assertThat(DianFileNames.xmlName(SalesDocumentKind.FV, "800197268", 2019, 11)).isEqualTo("fv0800197268000190000000B.xml");
        assertThat(DianFileNames.xmlName(SalesDocumentKind.NC, "900692653", 2027, 1)).isEqualTo("nc09006926530002700000001.xml");
        assertThat(DianFileNames.zipName("900.692.653", 2026, 255)).isEqualTo("z090069265300026000000FF.zip");
    }

    @Test
    @DisplayName("Consecutivo y NIT fuera de rango se rechazan")
    void invalid() {
        assertThatThrownBy(() -> DianFileNames.zipName("900692653", 2026, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DianFileNames.zipName("123456789012", 2026, 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("El ZIP lleva un solo XML con su nombre y contenido intactos")
    void zip() throws Exception {
        byte[] xml = "<Invoice>Quind\u00edo</Invoice>".getBytes(StandardCharsets.UTF_8);
        byte[] zip = DianFileNames.zip("fv0900692653000260000000A.xml", xml);
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e = in.getNextEntry();
            assertThat(e.getName()).isEqualTo("fv0900692653000260000000A.xml");
            assertThat(in.readAllBytes()).isEqualTo(xml);
            assertThat(in.getNextEntry()).isNull();
        }
    }
}
