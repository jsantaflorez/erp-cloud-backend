package com.erp.erp_cloud.service.billing.dian;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE paso 5.3: the SOAP client against a local fake of the DIAN service (no network). */
class DianSoapClientTest {

    static HttpServer server;
    static URI endpoint;
    static DianSigningCredential cred;
    static final AtomicReference<String> lastBody = new AtomicReference<>();
    static final AtomicReference<String> lastContentType = new AtomicReference<>();
    static final AtomicReference<String> nextResponse = new AtomicReference<>();
    static final AtomicReference<Integer> nextStatus = new AtomicReference<>(200);

    @BeforeAll
    static void start() throws Exception {
        Path dir = Files.createTempDirectory("fe-soap");
        char[] pw = UUID.randomUUID().toString().toCharArray();
        Path file = dir.resolve("prueba.p12");
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "fe", "-keyalg", "RSA", "-keysize", "2048", "-sigalg", "SHA256withRSA",
                "-validity", "30", "-dname", "CN=EMPRESA PRUEBA SAS, C=CO", "-storetype", "PKCS12",
                "-keystore", file.toString(), "-storepass", new String(pw), "-keypass", new String(pw))
                .redirectErrorStream(true).start();
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        cred = DianSigningCredential.fromPkcs12(Files.readAllBytes(file), pw);
        Files.delete(file);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/WcfDianCustomerServices.svc", ex -> {
            lastContentType.set(ex.getRequestHeaders().getFirst("Content-Type"));
            lastBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = nextResponse.get().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", "application/soap+xml; charset=utf-8");
            ex.sendResponseHeaders(nextStatus.get(), out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/WcfDianCustomerServices.svc");
    }

    @AfterAll
    static void stop() {
        server.stop(0);
    }

    static DianSoapClient client() {
        return new DianSoapClient(endpoint, HttpClient.newHttpClient(), Duration.ofSeconds(10),
                Clock.fixed(Instant.parse("2026-12-28T13:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    @DisplayName("SendTestSetAsync: SOAP 1.2 con WS-Security firmado sobre wsa:To; devuelve el ZipKey")
    void sendTestSet_signedEnvelope_returnsZipKey() throws Exception {
        nextStatus.set(200);
        nextResponse.set(SEND_OK);
        byte[] zip = DianFileNames.zip("fv0900692653000260000000A.xml", "<Invoice/>".getBytes(StandardCharsets.UTF_8));

        DianResponse r = client().sendTestSetAsync(cred, "z090069265300026000000AA.zip", zip, "test-set-1");

        assertThat(r.zipKey()).isEqualTo("7922ef9e-e4df-4f29-bdd0-eb3dc92f083e");
        assertThat(r.valid()).isNull();
        assertThat(r.errors()).isEmpty();
        assertThat(lastContentType.get()).startsWith("application/soap+xml;charset=UTF-8")
                .contains("action=\"http://wcf.dian.colombia/IWcfDianCustomerServices/SendTestSetAsync\"");

        Document req = DianXmlSigner.parse(lastBody.get());
        assertThat(text(req, DianSoapClient.WCF, "fileName")).isEqualTo("z090069265300026000000AA.zip");
        assertThat(text(req, DianSoapClient.WCF, "testSetId")).isEqualTo("test-set-1");
        assertThat(Base64.getDecoder().decode(text(req, DianSoapClient.WCF, "contentFile"))).isEqualTo(zip);
        assertThat(text(req, DianSoapClient.WSA, "To")).isEqualTo(endpoint.toString());
        assertThat(text(req, DianSoapClient.WSU, "Created")).isEqualTo("2026-12-28T13:00:00Z");
        assertThat(lastBody.get()).doesNotContain("&#13;");

        // The WS-Security signature verifies with the certificate sent in the BinarySecurityToken.
        Element to = (Element) req.getElementsByTagNameNS(DianSoapClient.WSA, "To").item(0);
        to.setIdAttributeNS(DianSoapClient.WSU, "Id", true);
        byte[] bst = Base64.getDecoder().decode(text(req, DianSoapClient.WSSE, "BinarySecurityToken"));
        assertThat(bst).isEqualTo(cred.certificate().getEncoded());
        Element sig = (Element) req.getElementsByTagNameNS(DianXmlSigner.DS, "Signature").item(0);
        DOMValidateContext vc = new DOMValidateContext(cred.certificate().getPublicKey(), sig);
        assertThat(XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(vc).validate(vc)).isTrue();
    }

    @Test
    @DisplayName("GetStatusZip rechazado: IsValid false, codigo 99 y las reglas en la lista de errores")
    void status_rejected_parsesRules() {
        nextStatus.set(200);
        nextResponse.set(STATUS_REJECTED);
        DianResponse r = client().getStatusZip(cred, "25bb87aa-533d-4936-81d5-3487b54533b6");

        assertThat(r.valid()).isFalse();
        assertThat(r.accepted()).isFalse();
        assertThat(r.statusCode()).isEqualTo("99");
        assertThat(r.errors()).containsExactly(
                "Regla: ZE02, Rechazo: Valor de la firma inv\u00e1lido.",
                "Regla: FAK61, Rechazo: Si el valor de AdditionalAccountID es igual a \"2\" y el grupo no es informado.");
        assertThat(r.documentKey()).isEqualTo("abc123");
        assertThat(lastBody.get()).contains("<wcf:trackId>25bb87aa-533d-4936-81d5-3487b54533b6</wcf:trackId>");
    }

    @Test
    @DisplayName("GetStatusZip aceptado: accepted() verdadero, CUFE y ApplicationResponse")
    void status_accepted() {
        nextStatus.set(200);
        nextResponse.set(STATUS_OK);
        DianResponse r = client().getStatusZip(cred, "7922ef9e-e4df-4f29-bdd0-eb3dc92f083e");
        assertThat(r.accepted()).isTrue();
        assertThat(r.statusMessage()).contains("ha sido autorizada");
        assertThat(r.applicationResponseBase64()).isEqualTo("UEsDBA==");
        assertThat(r.xmlFileName()).isEqualTo("fv0900692653000260000000A");
    }

    @Test
    @DisplayName("SOAP Fault o HTTP de error: excepcion con el motivo, sin el mensaje enviado")
    void fault_andHttpError() {
        nextStatus.set(500);
        nextResponse.set(FAULT);
        assertThatThrownBy(() -> client().getStatus(cred, "cufe-1"))
                .isInstanceOf(DianServiceException.class)
                .hasMessageContaining("Error de prueba en el servicio")
                .hasMessageNotContaining("BinarySecurityToken")
                .satisfies(e -> assertThat(((DianServiceException) e).isTransport()).isFalse());

        nextStatus.set(503);
        nextResponse.set("Service Unavailable");
        assertThatThrownBy(() -> client().getStatus(cred, "cufe-1"))
                .isInstanceOf(DianServiceException.class).hasMessageContaining("503");
    }

    @Test
    @DisplayName("Sin respuesta de la DIAN: excepcion de transporte (para reintentar consultando el estado)")
    void noAnswer_transportError() {
        DianSoapClient dead = new DianSoapClient(URI.create("http://127.0.0.1:1/WcfDianCustomerServices.svc"),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(), Duration.ofSeconds(2), Clock.systemUTC());
        assertThatThrownBy(() -> dead.getStatus(cred, "cufe-1"))
                .isInstanceOf(DianServiceException.class)
                .satisfies(e -> assertThat(((DianServiceException) e).isTransport()).isTrue());
    }

    private static String text(Document doc, String ns, String name) {
        return doc.getElementsByTagNameNS(ns, name).item(0).getTextContent();
    }

    // ------------------------------------------------------------------ fixtures (shape of real DIAN answers)

    static final String HEAD = "<s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\" xmlns:a=\"http://www.w3.org/2005/08/addressing\"><s:Header/><s:Body>";
    static final String TAIL = "</s:Body></s:Envelope>";

    static final String SEND_OK = HEAD + "<SendTestSetAsyncResponse xmlns=\"http://wcf.dian.colombia\"><SendTestSetAsyncResult"
            + " xmlns:b=\"http://schemas.datacontract.org/2004/07/UploadDocumentResponse\" xmlns:i=\"http://www.w3.org/2001/XMLSchema-instance\">"
            + "<b:ErrorMessageList i:nil=\"true\" xmlns:c=\"http://schemas.datacontract.org/2004/07/XmlParamsResponseTrackId\"/>"
            + "<b:ZipKey>7922ef9e-e4df-4f29-bdd0-eb3dc92f083e</b:ZipKey></SendTestSetAsyncResult></SendTestSetAsyncResponse>" + TAIL;

    static final String STATUS_REJECTED = HEAD + "<GetStatusZipResponse xmlns=\"http://wcf.dian.colombia\"><GetStatusZipResult"
            + " xmlns:b=\"http://schemas.datacontract.org/2004/07/DianResponse\" xmlns:i=\"http://www.w3.org/2001/XMLSchema-instance\"><b:DianResponse>"
            + "<b:ErrorMessage xmlns:c=\"http://schemas.microsoft.com/2003/10/Serialization/Arrays\">"
            + "<c:string>Regla: ZE02, Rechazo: Valor de la firma inv\u00e1lido.</c:string>"
            + "<c:string>Regla: FAK61, Rechazo: Si el valor de AdditionalAccountID es igual a \"2\" y el grupo no es informado.</c:string></b:ErrorMessage>"
            + "<b:IsValid>false</b:IsValid><b:StatusCode>99</b:StatusCode><b:StatusDescription>Validaci\u00f3n contiene errores en campos mandatorios.</b:StatusDescription>"
            + "<b:StatusMessage>Documento con errores en campos mandatorios.</b:StatusMessage><b:XmlBase64Bytes>UEsDBA==</b:XmlBase64Bytes>"
            + "<b:XmlBytes i:nil=\"true\"/><b:XmlDocumentKey>abc123</b:XmlDocumentKey><b:XmlFileName>fv0900692653000260000000A</b:XmlFileName>"
            + "</b:DianResponse></GetStatusZipResult></GetStatusZipResponse>" + TAIL;

    static final String STATUS_OK = STATUS_REJECTED
            .replaceAll("<b:ErrorMessage xmlns:c=\"[^\"]*\">.*?</b:ErrorMessage>", "<b:ErrorMessage xmlns:c=\"http://schemas.microsoft.com/2003/10/Serialization/Arrays\"/>")
            .replace("<b:IsValid>false</b:IsValid><b:StatusCode>99</b:StatusCode>", "<b:IsValid>true</b:IsValid><b:StatusCode>00</b:StatusCode>")
            .replace("Documento con errores en campos mandatorios.", "La Factura electr\u00f3nica SETP-990000002, ha sido autorizada.");

    static final String FAULT = HEAD + "<s:Fault><s:Code><s:Value>s:Sender</s:Value></s:Code><s:Reason>"
            + "<s:Text xml:lang=\"es-CO\">Error de prueba en el servicio</s:Text></s:Reason></s:Fault>" + TAIL;
}
