package com.erp.erp_cloud.service.billing.dian;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DianXmlSignerTest {

    @TempDir
    static Path dir;
    static byte[] p12;
    static char[] password;
    static DianSigningCredential cred;

    /** Throw-away self-signed certificate generated with the JDK keytool: no test keystore is committed. */
    @BeforeAll
    static void createCertificate() throws Exception {
        password = UUID.randomUUID().toString().toCharArray();
        Path file = dir.resolve("prueba.p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process p = new ProcessBuilder(keytool, "-genkeypair", "-alias", "fe", "-keyalg", "RSA", "-keysize", "2048",
                "-sigalg", "SHA256withRSA", "-validity", "30", "-dname", "CN=EMPRESA PRUEBA SAS, O=EMPRESA PRUEBA SAS, C=CO",
                "-storetype", "PKCS12", "-keystore", file.toString(),
                "-storepass", new String(password), "-keypass", new String(password))
                .redirectErrorStream(true).start();
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(new String(p.getInputStream().readAllBytes())).isZero();
        p12 = Files.readAllBytes(file);
        cred = DianSigningCredential.fromPkcs12(p12, password);
    }

    static String unsigned() {
        DianInvoiceData d = DianInvoiceXmlBuilderTest.data(DianInvoiceXmlBuilderTest.finalConsumer(), List.of(
                DianInvoiceXmlBuilderTest.line(1, "100000", "1", BigDecimal.ZERO,
                        List.of(DianInvoiceXmlBuilderTest.tax("01", "IVA", "19", "100000", "19000")))));
        return DianInvoiceXmlBuilder.build(d).xml();
    }

    static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 26, 10, 15, 0, 0, ZoneOffset.of("-05:00"));

    @Test
    @DisplayName("Firma XAdES-EPES valida, sin saltos de linea en el base64 (ZE02) y en la ultima extension")
    void sign_validAndWithoutLineBreaks() throws Exception {
        String signed = DianXmlSigner.sign(unsigned(), cred, NOW);

        assertThat(DianXmlSigner.verify(signed)).isTrue();
        assertThat(signed.contains("&#13;") || signed.contains("\r")).as("saltos de linea en la firma (ZE02)").isFalse();
        Document doc = DianXmlSigner.parse(signed);
        NodeList contents = doc.getElementsByTagNameNS(DianXmlSigner.EXT, "ExtensionContent");
        Element last = (Element) contents.item(contents.getLength() - 1);
        assertThat(last.getElementsByTagNameNS(DianXmlSigner.DS, "Signature").getLength()).isEqualTo(1);
        assertThat(doc.getElementsByTagNameNS(DianXmlSigner.DS, "Reference").getLength()).isEqualTo(3);
        assertThat(text(doc, DianXmlSigner.XADES, "SigningTime")).isEqualTo("2026-12-26T10:15:00.000-05:00");
        assertThat(text(doc, DianXmlSigner.XADES, "Identifier")).isEqualTo(DianXmlSigner.POLICY_URL);
        assertThat(text(doc, DianXmlSigner.XADES, "ClaimedRole")).isEqualTo("supplier");
        String sigValue = text(doc, DianXmlSigner.DS, "SignatureValue");
        assertThat(sigValue).doesNotContain("\n");
    }

    @Test
    @DisplayName("Un cambio despues de firmar invalida la firma")
    void tampered_failsVerification() {
        String signed = DianXmlSigner.sign(unsigned(), cred, NOW);
        String tampered = signed.replace(">119000.00</cbc:PayableAmount>", ">1.00</cbc:PayableAmount>");
        assertThat(tampered).isNotEqualTo(signed);
        assertThat(DianXmlSigner.verify(tampered)).isFalse();
    }

    @Test
    @DisplayName("No firma dos veces el mismo XML")
    void signTwice_rejected() {
        String signed = DianXmlSigner.sign(unsigned(), cred, NOW);
        assertThatThrownBy(() -> DianXmlSigner.sign(signed, cred, NOW))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("ya esta firmado");
    }

    @Test
    @DisplayName("Clave del certificado incorrecta: error claro sin repetir la clave")
    void wrongPassword_clearError() {
        String wrong = "clave-incorrecta-123";
        assertThatThrownBy(() -> DianSigningCredential.fromPkcs12(p12, wrong.toCharArray()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("archivo o clave incorrectos")
                .hasMessageNotContaining(wrong);
        assertThat(cred.certificate().getSubjectX500Principal().getName()).contains("EMPRESA PRUEBA SAS");
    }

    private static String text(Document doc, String ns, String name) {
        return doc.getElementsByTagNameNS(ns, name).item(0).getTextContent();
    }
}
