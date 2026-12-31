package com.erp.erp_cloud;

import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.DianSubmission;
import com.erp.erp_cloud.entity.SalesDocument;
import com.erp.erp_cloud.enums.DianOperation;
import com.erp.erp_cloud.enums.DianOutcome;
import com.erp.erp_cloud.enums.SalesDocumentStatus;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.SalesDocumentRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.billing.DianBillingService;
import com.erp.erp_cloud.service.billing.TestSetService;
import com.erp.erp_cloud.dto.billing.TestSetDtos;
import com.erp.erp_cloud.service.billing.dian.DianXmlSigner;
import com.sun.net.httpserver.HttpServer;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FE paso 5.4 C: sign -> send -> status, end to end against a local fake of the DIAN web service, with secrets and
 * files in temporary folders (provider=local). Each test creates its own company and rolls back.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class DianBillingFlowIntegrationTest {

    static final String HEAD = "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\"><s:Body>";
    static final String TAIL = "</s:Body></s:Envelope>";
    static final Path SECRETS;
    static final Path FILES;
    static final HttpServer DIAN;
    static final AtomicReference<String> lastZipName = new AtomicReference<>();
    static final AtomicReference<byte[]> lastZip = new AtomicReference<>();
    static final AtomicInteger failNextSends = new AtomicInteger();
    static final AtomicReference<String> statusCufe = new AtomicReference<>("");

    static {
        try {
            SECRETS = Files.createTempDirectory("fe-secrets");
            FILES = Files.createTempDirectory("fe-files");
            DIAN = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            DIAN.createContext("/dian", ex -> {
                String action = ex.getRequestHeaders().getFirst("Content-Type");
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String reply;
                int status = 200;
                if (action.contains("SendTestSetAsync")) {
                    if (failNextSends.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
                        reply = HEAD + "<s:Fault><s:Reason><s:Text>Servicio no disponible</s:Text></s:Reason></s:Fault>" + TAIL;
                        status = 500;
                    } else {
                        lastZipName.set(tag(body, "fileName"));
                        lastZip.set(Base64.getDecoder().decode(tag(body, "contentFile")));
                        reply = HEAD + "<SendTestSetAsyncResponse xmlns=\"http://wcf.dian.colombia\"><SendTestSetAsyncResult"
                                + " xmlns:b=\"http://schemas.datacontract.org/2004/07/UploadDocumentResponse\">"
                                + "<b:ZipKey>zip-key-1</b:ZipKey></SendTestSetAsyncResult></SendTestSetAsyncResponse>" + TAIL;
                    }
                } else {
                    reply = HEAD + "<GetStatusZipResponse xmlns=\"http://wcf.dian.colombia\"><GetStatusZipResult"
                            + " xmlns:b=\"http://schemas.datacontract.org/2004/07/DianResponse\"><b:DianResponse>"
                            + "<b:IsValid>true</b:IsValid><b:StatusCode>00</b:StatusCode><b:StatusDescription>Procesado Correctamente.</b:StatusDescription>"
                            + "<b:StatusMessage>Documento autorizado.</b:StatusMessage><b:XmlBase64Bytes>UEsDBA==</b:XmlBase64Bytes>"
                            + "<b:XmlDocumentKey>" + statusCufe.get() + "</b:XmlDocumentKey></b:DianResponse></GetStatusZipResult></GetStatusZipResponse>" + TAIL;
                }
                byte[] out = reply.getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status, out.length);
                ex.getResponseBody().write(out);
                ex.close();
            });
            DIAN.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }


    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.billing.secrets.provider", () -> "local");
        r.add("app.billing.secrets.local-dir", SECRETS::toString);
        r.add("app.billing.storage.provider", () -> "local");
        r.add("app.billing.storage.local-dir", FILES::toString);
        r.add("app.billing.dian.endpoint-override", () -> "http://127.0.0.1:" + DIAN.getAddress().getPort() + "/dian");
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DianBillingService billing;
    @Autowired private TestSetService testSet;
    @Autowired private com.erp.erp_cloud.service.billing.SalesDocumentService sales;
    @Autowired private SalesDocumentRepository documents;
    @PersistenceContext private EntityManager em;

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Firmar, enviar al set de pruebas y consultar: la factura queda aceptada y cada intento registrado")
    void signSendAndStatus() throws Exception {
        long[] ids = setUpCompanyWithInvoice();
        long company = ids[0];
        long doc = ids[1];
        TenantContext.setCurrentTenant(company);

        SalesDocument signed = billing.sign(doc);
        assertThat(signed.getCufeCude()).hasSize(96);
        assertThat(signed.getXmlFileName()).matches("fv\\d{10}000\\d{2}00000001\\.xml");
        assertThat(signed.getSignedXmlObject()).startsWith("company/" + company + "/");
        String xml = Files.readString(FILES.resolve(signed.getSignedXmlObject()), StandardCharsets.UTF_8);
        assertThat(DianXmlSigner.verify(xml)).isTrue();
        assertThat(xml).contains("<cbc:UUID schemeID=\"2\" schemeName=\"CUFE-SHA384\">" + signed.getCufeCude() + "</cbc:UUID>")
                .contains("<cbc:CityName>ARMENIA</cbc:CityName>").contains("O-13");
        assertThat(billing.sign(doc).getSignedXmlObject()).as("se firma una sola vez").isEqualTo(signed.getSignedXmlObject());

        DianSubmission sent = billing.send(doc);
        assertThat(sent.getOperation()).isEqualTo(DianOperation.SEND_TEST_SET);
        assertThat(sent.getOutcome()).isEqualTo(DianOutcome.IN_PROCESS);
        assertThat(sent.getTrackId()).isEqualTo("zip-key-1");
        assertThat(sent.getAttempt()).isEqualTo(1);
        assertThat(sent.getResponseObject()).startsWith("company/" + company + "/");
        assertThat(lastZipName.get()).isEqualTo("z" + signed.getXmlFileName().substring(2).replace(".xml", ".zip"));
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(lastZip.get()))) {
            assertThat(z.getNextEntry().getName()).isEqualTo(signed.getXmlFileName());
            assertThat(new String(z.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(xml);
        }
        assertThat(documents.findById(doc).orElseThrow().getStatus()).isEqualTo(SalesDocumentStatus.SENT);

        statusCufe.set(signed.getCufeCude());
        DianSubmission status = billing.refreshStatus(doc);
        assertThat(status.getOutcome()).isEqualTo(DianOutcome.ACCEPTED);
        assertThat(status.getAttempt()).isEqualTo(2);
        SalesDocument accepted = documents.findById(doc).orElseThrow();
        assertThat(accepted.getStatus()).isEqualTo(SalesDocumentStatus.ACCEPTED);
        assertThat(accepted.getDianValidatedAt()).isNotNull();
        assertThatThrownBy(() -> billing.send(doc)).hasMessageContaining("ya acepto");
        assertThat(billing.submissions(doc)).extracting(DianSubmission::getAttempt).containsExactly(1, 2);
    }

    @Test
    @DisplayName("Falla del servicio: se registra el intento, el documento no cambia y el reenvio usa el mismo XML")
    void serviceErrorThenResend() throws Exception {
        long[] ids = setUpCompanyWithInvoice();
        TenantContext.setCurrentTenant(ids[0]);
        SalesDocument signed = billing.sign(ids[1]);
        failNextSends.set(1);

        DianSubmission failed = billing.send(ids[1]);
        assertThat(failed.getOutcome()).isEqualTo(DianOutcome.SERVICE_ERROR);
        assertThat(failed.getStatusMessage()).contains("Servicio no disponible");
        assertThat(documents.findById(ids[1]).orElseThrow().getStatus()).isEqualTo(SalesDocumentStatus.ISSUED);

        DianSubmission retry = billing.send(ids[1]);
        assertThat(retry.getAttempt()).isEqualTo(2);
        assertThat(retry.getOutcome()).isEqualTo(DianOutcome.IN_PROCESS);
        assertThat(documents.findById(ids[1]).orElseThrow().getCufeCude()).isEqualTo(signed.getCufeCude());
    }

    @Test
    @DisplayName("Otra empresa no puede firmar, enviar ni ver los envios de un documento ajeno")
    void otherCompanyCannotTouchTheDocument() throws Exception {
        long[] a = setUpCompanyWithInvoice();
        long[] b = setUpCompanyWithInvoice();
        TenantContext.setCurrentTenant(b[0]);
        assertThatThrownBy(() -> billing.sign(a[1])).isInstanceOf(InvalidOperationException.class).hasMessageContaining("no encontrado");
        assertThatThrownBy(() -> billing.send(a[1])).hasMessageContaining("no encontrado");
        assertThatThrownBy(() -> billing.submissions(a[1])).hasMessageContaining("no encontrado");
    }

    @Test
    @DisplayName("Set de pruebas: crea, emite, firma y envia una factura; el resumen la cuenta y al consultar queda aceptada")
    void testSetAssistant() throws Exception {
        long[] ids = setUpCompanyWithInvoice();
        long company = ids[0];
        TenantContext.setCurrentTenant(company);
        long customer = documents.findById(ids[1]).orElseThrow().getCustomerId();

        TestSetDtos.DocumentRow row = testSet.createAndSend(new TestSetDtos.InvoiceRequest(customer, null, null, new java.math.BigDecimal("50000")));
        assertThat(row.number()).isEqualTo("SETP990000011");
        assertThat(row.status()).isEqualTo(SalesDocumentStatus.SENT);
        assertThat(row.lastOutcome()).isEqualTo(DianOutcome.IN_PROCESS);
        SalesDocument doc = documents.findById(row.id()).orElseThrow();
        assertThat(doc.getNotes()).contains("Set de pruebas");
        assertThat(doc.getPayableAmount()).isEqualByComparingTo("50000");

        TestSetDtos.Summary before = testSet.summary();
        assertThat(before.available()).isTrue();
        assertThat(before.total()).isEqualTo(1);
        assertThat(before.inProcess()).isEqualTo(1);

        statusCufe.set(doc.getCufeCude());
        TestSetDtos.Summary after = testSet.refresh(List.of(row.id()));
        assertThat(after.accepted()).isEqualTo(1);
        assertThat(after.inProcess()).isZero();
        assertThat(after.setAccepted()).isFalse();

        assertThatThrownBy(() -> testSet.refresh(List.of(1L, 2L, 3L, 4L, 5L, 6L))).hasMessageContaining("maximo 5");
        assertThatThrownBy(() -> testSet.createAndSend(new TestSetDtos.InvoiceRequest(customer, null, null, java.math.BigDecimal.ZERO)))
                .hasMessageContaining("mayor que cero");

        jdbc.update("UPDATE billing_settings SET test_set_id = NULL WHERE company_id = ?", company);
        em.clear();
        assertThat(testSet.summary().available()).isFalse();
        assertThatThrownBy(() -> testSet.createAndSend(new TestSetDtos.InvoiceRequest(customer, null, null, java.math.BigDecimal.TEN)))
                .hasMessageContaining("solo esta disponible");
    }

    @Test
    @DisplayName("Nota credito sobre una factura aceptada: CUDE con el PIN, CreditNote con la referencia y envio al set")
    void creditNoteFlow() throws Exception {
        long[] ids = setUpCompanyWithInvoice();
        long company = ids[0];
        TenantContext.setCurrentTenant(company);
        jdbc.update("UPDATE sales_documents SET status = 'ACCEPTED', cufe_cude = ? WHERE id = ?", "c".repeat(96), ids[1]);
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, 'NC', 'NC', 1, 1000, 1, '2020-01-01', '2099-12-31', 'ACTIVE', NOW(6))
                """, company);
        em.clear();
        long customer = documents.findById(ids[1]).orElseThrow().getCustomerId();

        SalesDocument draft = sales.saveDraft(new com.erp.erp_cloud.dto.billing.SalesDraftRequest(null,
                com.erp.erp_cloud.enums.SalesDocumentKind.NC, customer, "1", "10", null, "Devolucion parcial", ids[1], "1",
                List.of(new com.erp.erp_cloud.dto.billing.SalesDraftRequest.Line(null, "Servicio devuelto", null,
                        java.math.BigDecimal.ONE, new java.math.BigDecimal("50000"), null, null, List.of())), List.of()));
        sales.issue(draft.getId(), "");
        SalesDocument signed = billing.sign(draft.getId());
        assertThat(signed.getXmlFileName()).startsWith("nc");
        String xml = Files.readString(FILES.resolve(signed.getSignedXmlObject()), StandardCharsets.UTF_8);
        assertThat(DianXmlSigner.verify(xml)).isTrue();
        assertThat(xml).contains("<CreditNote ").contains("<cbc:CustomizationID>20</cbc:CustomizationID>")
                .contains("schemeName=\"CUDE-SHA384\">" + signed.getCufeCude())
                .contains("<cbc:ReferenceID>SETP990000010</cbc:ReferenceID>").contains("<cbc:ResponseCode>1</cbc:ResponseCode>")
                .contains("c".repeat(96)).doesNotContain("InvoiceControl");

        DianSubmission sent = billing.send(draft.getId());
        assertThat(sent.getOperation()).isEqualTo(DianOperation.SEND_TEST_SET);
        assertThat(sent.getOutcome()).isEqualTo(DianOutcome.IN_PROCESS);
    }

    // ------------------------------------------------------------------ fixtures

    /** Company in Armenia with FE settings, active certificate (temporary .p12), resolution and an ISSUED invoice. */
    private long[] setUpCompanyWithInvoice() throws Exception {
        String s = UUID.randomUUID().toString().substring(0, 8);
        City armenia = em.createQuery("SELECT c FROM City c WHERE c.code = '63001'", City.class).getSingleResult();
        Company c = new Company();
        c.setLegalName("FE FLUJO " + s);
        c.setTaxId("8" + String.format("%08d", Math.abs(s.hashCode() % 100000000)));
        c.setVerificationDigit(null); // the DV is computed from the NIT when missing
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(armenia);
        c.setAddress("Calle 19N 30-64");
        c.setEmail("flujo." + s + "@prueba.zoru");
        c.setTenantId("fe-flujo-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        long company = c.getId();

        // Throw-away certificate in the local secret store.
        char[] pw = UUID.randomUUID().toString().toCharArray();
        Path p12 = Files.createTempFile("fe", ".p12");
        Files.delete(p12);
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "fe", "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=FE FLUJO, C=CO", "-storetype", "PKCS12", "-keystore", p12.toString(),
                "-storepass", new String(pw), "-keypass", new String(pw)).redirectErrorStream(true).start();
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        jdbc.update("""
                INSERT INTO billing_certificates (company_id, secret_name, subject, issuer, serial_number, valid_from, valid_to, status, created_at)
                VALUES (?, 'pendiente', 'CN=FE FLUJO', 'CN=FE FLUJO', '1', NOW(6) - INTERVAL 1 DAY, NOW(6) + INTERVAL 30 DAY, 'ACTIVE', NOW(6))
                """, company);
        long cert = jdbc.queryForObject("SELECT MAX(id) FROM billing_certificates WHERE company_id = ?", Long.class, company);
        String certSecret = "fe-" + company + "-cert-" + cert;
        jdbc.update("UPDATE billing_certificates SET secret_name = ? WHERE id = ?", certSecret, cert);
        Files.write(SECRETS.resolve(certSecret), Files.readAllBytes(p12));
        Files.write(SECRETS.resolve(certSecret + "-pw"), new String(pw).getBytes(StandardCharsets.UTF_8));
        Files.delete(p12);
        Files.writeString(SECRETS.resolve("fe-" + company + "-pin"), "12345");

        jdbc.update("""
                INSERT INTO billing_settings (company_id, environment, channel, software_id, software_pin_secret, test_set_id,
                                              tax_level_codes, invoicing_enabled, created_at)
                VALUES (?, 'HABILITACION', 'DIAN_DIRECT', 'software-prueba', ?, 'test-set-prueba', 'O-13', 1, NOW(6))
                """, company, "fe-" + company + "-pin");
        jdbc.update("""
                INSERT INTO numbering_resolutions (company_id, doc_kind, resolution_number, prefix, range_from, range_to, next_no,
                                                   valid_from, valid_to, status, created_at)
                VALUES (?, 'FV', '18760000001', 'SETP', 990000000, 995000000, 990000011, '2019-01-19', '2030-01-19', 'ACTIVE', NOW(6))
                """, company);
        long resolution = jdbc.queryForObject("SELECT MAX(id) FROM numbering_resolutions WHERE company_id = ?", Long.class, company);
        jdbc.update("UPDATE numbering_resolutions SET technical_key_secret = ? WHERE id = ?", "fe-" + company + "-tk-" + resolution, resolution);
        Files.writeString(SECRETS.resolve("fe-" + company + "-tk-" + resolution), "clave-tecnica-prueba");

        jdbc.update("""
                INSERT INTO third_parties (company_id, active, document_number, document_type, verification_digit, person_type,
                                           tax_regime, business_name, address, billing_email, city_id)
                VALUES (?, 1, '800123456', 'NIT', 7, 'JURIDICA', 'VAT_REGISTERED', 'CLIENTE FLUJO SAS', 'Calle 1', 'c@cliente.co', ?)
                """, company, armenia.getId());
        long customer = jdbc.queryForObject("SELECT MAX(id) FROM third_parties WHERE company_id = ?", Long.class, company);

        jdbc.update("""
                INSERT INTO sales_documents (company_id, kind, status, resolution_id, prefix, number, issue_at, customer_id,
                                             line_extension_amount, tax_exclusive_amount, tax_total, payable_amount, created_at)
                VALUES (?, 'FV', 'ISSUED', ?, 'SETP', 990000010, NOW(6), ?, 100000.00, 100000.00, 19000.00, 119000.00, NOW(6))
                """, company, resolution, customer);
        long doc = jdbc.queryForObject("SELECT MAX(id) FROM sales_documents WHERE company_id = ?", Long.class, company);
        jdbc.update("""
                INSERT INTO sales_document_lines (company_id, document_id, line_no, description, quantity, unit_price, line_extension_amount)
                VALUES (?, ?, 1, 'Servicio de prueba', 1, 100000, 100000.00)
                """, company, doc);
        long line = jdbc.queryForObject("SELECT MAX(id) FROM sales_document_lines WHERE company_id = ?", Long.class, company);
        jdbc.update("""
                INSERT INTO sales_document_line_taxes (company_id, line_id, dian_tax_code, rate, taxable_amount, tax_amount)
                VALUES (?, ?, '01', 19, 100000.00, 19000.00)
                """, company, line);
        return new long[]{company, doc};
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<wcf:" + name + ">([^<]*)</wcf:" + name + ">").matcher(xml);
        return m.find() ? m.group(1) : null;
    }
}
