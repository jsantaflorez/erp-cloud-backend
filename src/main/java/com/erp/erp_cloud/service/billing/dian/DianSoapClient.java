package com.erp.erp_cloud.service.billing.dian;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.crypto.dom.DOMStructure;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.spec.ExcC14NParameterSpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * FE paso 5.3: client of the DIAN reception web service (WcfDianCustomerServices, SOAP 1.2 + WS-Security X.509),
 * ported from the spike accepted on 2026-12-24. Only the JDK: java.net.http and JSR 105.
 *
 * Operations: SendTestSetAsync (habilitacion), SendBillSync (production, one document), GetStatusZip (by ZipKey)
 * and GetStatus (by CUFE/CUDE, used before a resend so a document is never sent twice).
 * The WS-Security header signs wsa:To with the issuer's certificate (exclusive C14N, RSA-SHA256).
 *
 * Nothing is logged here. Errors carry the HTTP status and the SOAP fault reason, never the request.
 */
public class DianSoapClient {

    public static final URI HABILITACION = URI.create("https://vpfe-hab.dian.gov.co/WcfDianCustomerServices.svc");
    public static final URI PRODUCCION = URI.create("https://vpfe.dian.gov.co/WcfDianCustomerServices.svc");

    static final String SOAP = "http://www.w3.org/2003/05/soap-envelope";
    static final String WSA = "http://www.w3.org/2005/08/addressing";
    static final String WSSE = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd";
    static final String WSU = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd";
    static final String WCF = "http://wcf.dian.colombia";
    static final String X509_TOKEN = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-x509-token-profile-1.0#X509v3";
    static final String BASE64_BINARY = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary";
    /** Timestamp validity sent in the spike accepted by the DIAN (60 000 s); kept as proven. */
    static final Duration TIMESTAMP_VALIDITY = Duration.ofSeconds(60_000);

    private final URI endpoint;
    private final HttpClient http;
    private final Duration requestTimeout;
    private final Clock clock;

    public DianSoapClient(URI endpoint, HttpClient http, Duration requestTimeout, Clock clock) {
        this.endpoint = endpoint;
        this.http = http;
        this.requestTimeout = requestTimeout;
        this.clock = clock;
    }

    public static DianSoapClient forEnvironment(boolean production) {
        return new DianSoapClient(production ? PRODUCCION : HABILITACION,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build(),
                Duration.ofSeconds(120), Clock.systemUTC());
    }

    public DianResponse sendTestSetAsync(DianSigningCredential cred, String zipName, byte[] zip, String testSetId) {
        return call(cred, "SendTestSetAsync", "<wcf:fileName>" + DianInvoiceXmlBuilder.esc(zipName) + "</wcf:fileName>"
                + "<wcf:contentFile>" + Base64.getEncoder().encodeToString(zip) + "</wcf:contentFile>"
                + "<wcf:testSetId>" + DianInvoiceXmlBuilder.esc(testSetId) + "</wcf:testSetId>");
    }

    public DianResponse sendBillSync(DianSigningCredential cred, String zipName, byte[] zip) {
        return call(cred, "SendBillSync", "<wcf:fileName>" + DianInvoiceXmlBuilder.esc(zipName) + "</wcf:fileName>"
                + "<wcf:contentFile>" + Base64.getEncoder().encodeToString(zip) + "</wcf:contentFile>");
    }

    public DianResponse getStatusZip(DianSigningCredential cred, String zipKey) {
        return call(cred, "GetStatusZip", "<wcf:trackId>" + DianInvoiceXmlBuilder.esc(zipKey) + "</wcf:trackId>");
    }

    public DianResponse getStatus(DianSigningCredential cred, String documentKey) {
        return call(cred, "GetStatus", "<wcf:trackId>" + DianInvoiceXmlBuilder.esc(documentKey) + "</wcf:trackId>");
    }

    // ------------------------------------------------------------------ SOAP

    DianResponse call(DianSigningCredential cred, String operation, String params) {
        String action = WCF + "/IWcfDianCustomerServices/" + operation;
        String envelope = envelope(cred, action, "<wcf:" + operation + ">" + params + "</wcf:" + operation + ">");
        HttpRequest req = HttpRequest.newBuilder(endpoint)
                .timeout(requestTimeout)
                .header("Content-Type", "application/soap+xml;charset=UTF-8;action=\"" + action + "\"")
                .POST(HttpRequest.BodyPublishers.ofString(envelope, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp;
        try {
            resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new DianServiceException("La DIAN no respondio (" + e.getClass().getSimpleName() + ").", true, 0, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DianServiceException("Envio a la DIAN interrumpido.", true, 0, e);
        }
        return parse(resp.statusCode(), resp.body());
    }

    /** SOAP 1.2 envelope with wsse:Security (Timestamp, BinarySecurityToken, Signature over wsa:To). */
    String envelope(DianSigningCredential cred, String action, String body) {
        try {
            Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
            String toId = "id-" + UUID.randomUUID();
            String bstId = "X509-" + UUID.randomUUID();
            String xml = "<soap:Envelope xmlns:soap=\"" + SOAP + "\" xmlns:wcf=\"" + WCF + "\">"
                    + "<soap:Header xmlns:wsa=\"" + WSA + "\">"
                    + "<wsse:Security xmlns:wsse=\"" + WSSE + "\" xmlns:wsu=\"" + WSU + "\">"
                    + "<wsu:Timestamp wsu:Id=\"TS-" + UUID.randomUUID() + "\"><wsu:Created>" + now + "</wsu:Created>"
                    + "<wsu:Expires>" + now.plus(TIMESTAMP_VALIDITY) + "</wsu:Expires></wsu:Timestamp>"
                    + "<wsse:BinarySecurityToken EncodingType=\"" + BASE64_BINARY + "\" ValueType=\"" + X509_TOKEN
                    + "\" wsu:Id=\"" + bstId + "\">" + Base64.getEncoder().encodeToString(cred.certificate().getEncoded())
                    + "</wsse:BinarySecurityToken></wsse:Security>"
                    + "<wsa:Action>" + action + "</wsa:Action>"
                    + "<wsa:To wsu:Id=\"" + toId + "\" xmlns:wsu=\"" + WSU + "\">" + endpoint + "</wsa:To>"
                    + "</soap:Header><soap:Body>" + body + "</soap:Body></soap:Envelope>";
            Document doc = DianXmlSigner.parse(xml);
            Element security = (Element) doc.getElementsByTagNameNS(WSSE, "Security").item(0);
            Element to = (Element) doc.getElementsByTagNameNS(WSA, "To").item(0);

            XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
            Reference ref = fac.newReference("#" + toId, fac.newDigestMethod(DigestMethod.SHA256, null),
                    List.of(fac.newTransform(CanonicalizationMethod.EXCLUSIVE, new ExcC14NParameterSpec(List.of("soap", "wcf")))),
                    null, null);
            SignedInfo si = fac.newSignedInfo(
                    fac.newCanonicalizationMethod(CanonicalizationMethod.EXCLUSIVE, new ExcC14NParameterSpec(List.of("wsa", "soap", "wcf"))),
                    fac.newSignatureMethod(SignatureMethod.RSA_SHA256, null), List.of(ref));
            Element str = doc.createElementNS(WSSE, "wsse:SecurityTokenReference");
            Element r = doc.createElementNS(WSSE, "wsse:Reference");
            r.setAttribute("URI", "#" + bstId);
            r.setAttribute("ValueType", X509_TOKEN);
            str.appendChild(r);
            KeyInfo ki = fac.getKeyInfoFactory().newKeyInfo(List.of(new DOMStructure(str)), "KI-" + UUID.randomUUID());
            XMLSignature sig = fac.newXMLSignature(si, ki, null, "SIG-" + UUID.randomUUID(), null);
            DOMSignContext ctx = new DOMSignContext(cred.key(), security);
            ctx.setDefaultNamespacePrefix("ds");
            ctx.setIdAttributeNS(to, WSU, "Id");
            sig.sign(ctx);
            return DianXmlSigner.serialize(doc);
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo preparar el mensaje para la DIAN.", e);
        }
    }

    /** Parses the answer by local names (the DIAN mixes namespaces per operation). */
    static DianResponse parse(int httpStatus, String body) {
        if (httpStatus != 200 && (body == null || !body.stripLeading().startsWith("<"))) {
            throw new DianServiceException("La DIAN respondio HTTP " + httpStatus + ".", false, httpStatus, null);
        }
        Document doc;
        try {
            doc = DianXmlSigner.parse(body == null ? "" : body);
        } catch (Exception e) {
            throw new DianServiceException("Respuesta de la DIAN ilegible (HTTP " + httpStatus + ").", false, httpStatus, e);
        }
        Element fault = first(doc, "Fault");
        if (fault != null) {
            String reason = text(fault, "Text");
            throw new DianServiceException("La DIAN rechazo la solicitud: " + (reason == null ? "sin detalle" : reason)
                    + " (HTTP " + httpStatus + ").", false, httpStatus, null);
        }
        if (httpStatus != 200) {
            throw new DianServiceException("La DIAN respondio HTTP " + httpStatus + ".", false, httpStatus, null);
        }
        List<String> errors = new ArrayList<>();
        for (String container : List.of("ErrorMessage", "ErrorMessageList")) {
            NodeList nl = doc.getElementsByTagNameNS("*", container);
            for (int i = 0; i < nl.getLength(); i++) {
                for (Node n = nl.item(i).getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n instanceof Element e) {
                        String t = e.getTextContent().trim();
                        if (!t.isEmpty()) errors.add(t.replaceAll("\\s+", " "));
                    }
                }
            }
        }
        String valid = text(doc.getDocumentElement(), "IsValid");
        return new DianResponse(httpStatus, text(doc.getDocumentElement(), "ZipKey"),
                valid == null ? null : Boolean.valueOf(valid.trim()),
                text(doc.getDocumentElement(), "StatusCode"), text(doc.getDocumentElement(), "StatusDescription"),
                text(doc.getDocumentElement(), "StatusMessage"), List.copyOf(errors),
                text(doc.getDocumentElement(), "XmlDocumentKey"), text(doc.getDocumentElement(), "XmlFileName"),
                text(doc.getDocumentElement(), "XmlBase64Bytes"), body);
    }

    private static Element first(Document doc, String localName) {
        return (Element) doc.getElementsByTagNameNS("*", localName).item(0);
    }

    private static String text(Element parent, String localName) {
        Element e = (Element) parent.getElementsByTagNameNS("*", localName).item(0);
        if (e == null || "true".equals(e.getAttributeNS("http://www.w3.org/2001/XMLSchema-instance", "nil"))) return null;
        String t = e.getTextContent().trim();
        return t.isEmpty() ? null : t;
    }
}
