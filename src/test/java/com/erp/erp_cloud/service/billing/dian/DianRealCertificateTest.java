package com.erp.erp_cloud.service.billing.dian;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStreamReader;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.X509Certificate;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * FE paso 5.2: check with the REAL certificate of habilitacion (SIEWIN S.A.S.). Skipped in CI and in a normal
 * build: it only runs when the environment variable ZORU_FE_SPIKE_CONFIG points to the spike properties file
 * (C:\\work\\fe-spike\\secrets\\spike.properties, outside Git). The file holds the .p12 path and its password;
 * this test reads them, never prints them, and wipes the buffers after loading.
 *
 * PowerShell, only for this run:
 *   $env:ZORU_FE_SPIKE_CONFIG = "C:\\work\\fe-spike\\secrets\\spike.properties"
 *   .\\gradlew.bat test --tests "*DianRealCertificateTest"
 *   Remove-Item Env:ZORU_FE_SPIKE_CONFIG
 *
 * Trust: the chain is checked link by link (each certificate signed by the next one). Checking the root
 * against the ONAC list of accredited CAs is the DIAN's job; it is not repeated here.
 */
@EnabledIfEnvironmentVariable(named = "ZORU_FE_SPIKE_CONFIG", matches = ".+")
class DianRealCertificateTest {

    @Test
    @DisplayName("Certificado real: vigente, cadena integra, NIT del titular, firma valida y XML UTF-8 sin BOM")
    void realCertificate() throws Exception {
        Properties p = new Properties();
        try (Reader r = new InputStreamReader(Files.newInputStream(Path.of(System.getenv("ZORU_FE_SPIKE_CONFIG"))), StandardCharsets.UTF_8)) {
            p.load(r);
        }
        byte[] p12 = Files.readAllBytes(Path.of(p.getProperty("certPath")));
        char[] password = p.getProperty("certPassword").toCharArray();
        p.remove("certPassword");
        DianSigningCredential cred;
        try {
            cred = DianSigningCredential.fromPkcs12(p12, password);
        } finally {
            Arrays.fill(p12, (byte) 0);
            Arrays.fill(password, '\0');
        }

        // Vigencia y cadena
        X509Certificate cert = cred.certificate();
        cert.checkValidity();
        assertThat(cred.chain()).as("cadena completa en el .p12").hasSizeGreaterThanOrEqualTo(2);
        for (int i = 0; i + 1 < cred.chain().size(); i++) {
            X509Certificate c = cred.chain().get(i);
            X509Certificate issuer = cred.chain().get(i + 1);
            assertThat(c.getIssuerX500Principal()).isEqualTo(issuer.getSubjectX500Principal());
            c.verify(issuer.getPublicKey());
            issuer.checkValidity();
        }
        // Regla ZE03: el NIT del emisor debe ser el del titular del certificado (atributo serialNumber 2.5.4.5).
        String nit = p.getProperty("nit");
        assertThat(cert.getSubjectX500Principal().getName()).contains(hexOf(nit));

        // Firma sobre una factura con tildes, como la que se envia
        DianInvoiceData.Address addr = new DianInvoiceData.Address(p.getProperty("direccion"), p.getProperty("ciudadCodigo"),
                p.getProperty("ciudadNombre"), p.getProperty("deptoCodigo"), "Quind\u00edo", "CO", "Colombia");
        DianInvoiceData.Party supplier = new DianInvoiceData.Party("1", "31", nit, p.getProperty("dv"),
                p.getProperty("razonSocial"), p.getProperty("responsabilidades"), "01", "IVA", addr, p.getProperty("correo"));
        DianInvoiceData d = new DianInvoiceData(false, "software-de-prueba", "pin-de-prueba", "clave-de-prueba",
                new DianInvoiceData.Resolution("18760000001", LocalDate.of(2019, 1, 19), LocalDate.of(2030, 1, 19), 990000000L, 995000000L),
                "SETP", 990000001L, LocalDate.now(), LocalTime.of(10, 0), null, "1", "10", "COP", "Revisi\u00f3n de firma",
                supplier, DianInvoiceXmlBuilderTest.finalConsumer(),
                List.of(DianInvoiceXmlBuilderTest.line(1, "100000", "1", BigDecimal.ZERO,
                        List.of(DianInvoiceXmlBuilderTest.tax("01", "IVA", "19", "100000", "19000")))),
                new BigDecimal("100000"), new BigDecimal("100000"), new BigDecimal("119000"));
        String signed = DianXmlSigner.sign(DianInvoiceXmlBuilder.build(d).xml(), cred, OffsetDateTime.now(ZoneOffset.of("-05:00")));

        assertThat(DianXmlSigner.verify(signed)).isTrue();
        assertThat(signed).doesNotContain("&#13;").startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"");
        byte[] bytes = signed.getBytes(StandardCharsets.UTF_8);
        assertThat(bytes[0]).as("sin BOM").isEqualTo((byte) '<');
        assertThat(signed).contains("Quind\u00edo").contains("Revisi\u00f3n de firma");
    }

    /** RFC 2253 prints serialNumber as #130a + hex of the ASCII digits (PrintableString). */
    private static String hexOf(String digits) {
        StringBuilder sb = new StringBuilder();
        for (char c : digits.toCharArray()) sb.append(String.format("%02x", (int) c));
        return sb.toString();
    }
}
