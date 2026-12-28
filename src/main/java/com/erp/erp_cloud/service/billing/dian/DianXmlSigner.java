package com.erp.erp_cloud.service.billing.dian;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.security.auth.x500.X500Principal;
import javax.xml.crypto.AlgorithmMethod;
import javax.xml.crypto.KeySelector;
import javax.xml.crypto.KeySelectorResult;
import javax.xml.crypto.XMLCryptoContext;
import javax.xml.crypto.dom.DOMStructure;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLObject;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.keyinfo.X509Data;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.ByteArrayInputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * FE paso 5.2: XAdES-EPES signature of a DIAN document with the DIAN signature policy v2, using only the JDK
 * (JSR 105). Ported from the spike accepted by the DIAN on 2026-12-24.
 *
 * Signature: RSA-SHA256, inclusive C14N, three references (whole document enveloped, KeyInfo, SignedProperties),
 * full certificate chain in KeyInfo and in SigningCertificate, issuer names in RFC 2253, ClaimedRole "supplier".
 * It is placed in the LAST ext:ExtensionContent, which the XML builder leaves empty.
 */
public final class DianXmlSigner {

    static {
        // Rule ZE02 (spike, 2026-12-24): by default the JDK wraps the base64 of SignatureValue, DigestValue and the
        // certificates with CR line breaks ("&#13;" once serialized) and the DIAN (.NET) then computes a different
        // value -> "Valor de la firma invalido". The JDK reads it once, when its XML security classes load, so it is
        // also set at JVM start (ErpCloudApplication.main and the Gradle test tasks); sign() refuses a bad result.
        System.setProperty("com.sun.org.apache.xml.internal.security.ignoreLineBreaks", "true");
    }

    static final String DS = "http://www.w3.org/2000/09/xmldsig#";
    static final String XADES = "http://uri.etsi.org/01903/v1.3.2#";
    static final String EXT = "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2";
    static final String POLICY_URL = "https://facturaelectronica.dian.gov.co/politicadefirma/v1/politicadefirmav2.pdf";
    static final String POLICY_HASH = "dMoMvtcG5aIzgYo0tIsSQeVJBDnUnfSOfBpxXrmor0Y=";
    private static final DateTimeFormatter SIGNING_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

    private DianXmlSigner() {}

    /** Signs the unsigned XML produced by {@link DianInvoiceXmlBuilder}; signingTime goes in xades:SigningTime. */
    public static String sign(String unsignedXml, DianSigningCredential cred, OffsetDateTime signingTime) {
        try {
            Document doc = parse(unsignedXml);
            NodeList contents = doc.getElementsByTagNameNS(EXT, "ExtensionContent");
            if (contents.getLength() < 2) throw new IllegalArgumentException("El XML no tiene la extension vacia para la firma.");
            Element target = (Element) contents.item(contents.getLength() - 1);
            if (target.hasChildNodes()) throw new IllegalArgumentException("El XML ya esta firmado.");

            XMLSignatureFactory fac = XMLSignatureFactory.getInstance("DOM");
            String id = "xmldsig-" + UUID.randomUUID();
            DigestMethod sha256 = fac.newDigestMethod(DigestMethod.SHA256, null);
            Reference refDoc = fac.newReference("", sha256,
                    List.of(fac.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null)), null, id + "-ref0");
            Reference refKeyInfo = fac.newReference("#" + id + "-keyinfo", sha256);
            Reference refProps = fac.newReference("#" + id + "-signedprops", sha256, null,
                    "http://uri.etsi.org/01903#SignedProperties", null);
            SignedInfo si = fac.newSignedInfo(
                    fac.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                    fac.newSignatureMethod(SignatureMethod.RSA_SHA256, null), List.of(refDoc, refKeyInfo, refProps));
            KeyInfoFactory kif = fac.getKeyInfoFactory();
            KeyInfo ki = kif.newKeyInfo(List.of(kif.newX509Data(new ArrayList<Object>(cred.chain()))), id + "-keyinfo");

            Element qp = doc.createElementNS(XADES, "xades:QualifyingProperties");
            qp.setAttribute("Target", "#" + id);
            Element sp = el(doc, qp, XADES, "xades:SignedProperties", null);
            sp.setAttribute("Id", id + "-signedprops");
            sp.setIdAttribute("Id", true);
            Element ssp = el(doc, sp, XADES, "xades:SignedSignatureProperties", null);
            el(doc, ssp, XADES, "xades:SigningTime", signingTime.format(SIGNING_TIME));
            Element sc = el(doc, ssp, XADES, "xades:SigningCertificate", null);
            for (X509Certificate c : cred.chain()) {
                Element ce = el(doc, sc, XADES, "xades:Cert", null);
                Element cd = el(doc, ce, XADES, "xades:CertDigest", null);
                el(doc, cd, DS, "ds:DigestMethod", null).setAttribute("Algorithm", DigestMethod.SHA256);
                el(doc, cd, DS, "ds:DigestValue",
                        Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(c.getEncoded())));
                Element is = el(doc, ce, XADES, "xades:IssuerSerial", null);
                el(doc, is, DS, "ds:X509IssuerName", c.getIssuerX500Principal().getName(X500Principal.RFC2253));
                el(doc, is, DS, "ds:X509SerialNumber", c.getSerialNumber().toString());
            }
            Element spi = el(doc, ssp, XADES, "xades:SignaturePolicyIdentifier", null);
            Element spid = el(doc, spi, XADES, "xades:SignaturePolicyId", null);
            Element polId = el(doc, spid, XADES, "xades:SigPolicyId", null);
            el(doc, polId, XADES, "xades:Identifier", POLICY_URL);
            Element polHash = el(doc, spid, XADES, "xades:SigPolicyHash", null);
            el(doc, polHash, DS, "ds:DigestMethod", null).setAttribute("Algorithm", DigestMethod.SHA256);
            el(doc, polHash, DS, "ds:DigestValue", POLICY_HASH);
            Element role = el(doc, ssp, XADES, "xades:SignerRole", null);
            Element claimed = el(doc, role, XADES, "xades:ClaimedRoles", null);
            el(doc, claimed, XADES, "xades:ClaimedRole", "supplier");

            XMLObject obj = fac.newXMLObject(List.of(new DOMStructure(qp)), null, null, null);
            XMLSignature sig = fac.newXMLSignature(si, ki, List.of(obj), id, id + "-sigvalue");
            DOMSignContext ctx = new DOMSignContext(cred.key(), target);
            ctx.setDefaultNamespacePrefix("ds");
            ctx.setIdAttributeNS(sp, null, "Id");
            sig.sign(ctx);
            String signed = serialize(doc);
            if (signed.contains("&#13;") || signed.contains("\r")) {
                // Fail-safe: the property above came too late (the JDK classes were already loaded). The DIAN would
                // reject this document with ZE02, so it is never returned.
                throw new IllegalStateException("La firma salio con saltos de linea (regla DIAN ZE02): revisar que la "
                        + "propiedad com.sun.org.apache.xml.internal.security.ignoreLineBreaks se fije al arrancar la JVM.");
            }
            return signed;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo firmar el documento electronico.", e);
        }
    }

    /** Cryptographic check of the signature with the certificate it carries (used before sending and in tests). */
    public static boolean verify(String signedXml) {
        try {
            Document doc = parse(signedXml);
            Element sigEl = (Element) doc.getElementsByTagNameNS(DS, "Signature").item(0);
            if (sigEl == null) return false;
            NodeList props = doc.getElementsByTagNameNS(XADES, "SignedProperties");
            if (props.getLength() > 0) ((Element) props.item(0)).setIdAttribute("Id", true);
            DOMValidateContext vc = new DOMValidateContext(new KeySelector() {
                @Override
                public KeySelectorResult select(KeyInfo ki, Purpose purpose, AlgorithmMethod m, XMLCryptoContext c) {
                    for (Object o : ki.getContent()) {
                        if (o instanceof X509Data x) {
                            for (Object v : x.getContent()) {
                                if (v instanceof X509Certificate cert) {
                                    PublicKey k = cert.getPublicKey();
                                    return () -> k;
                                }
                            }
                        }
                    }
                    return null;
                }
            }, sigEl);
            return XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(vc).validate(vc);
        } catch (Exception e) {
            return false;
        }
    }

    static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setExpandEntityReferences(false);
        var builder = f.newDocumentBuilder();
        // Quiet: the default handler prints "[Fatal Error]" to stderr; the exception already carries the cause.
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler() {
            @Override
            public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
                throw e;
            }
        });
        return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    static String serialize(Document doc) throws Exception {
        var t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        StringWriter w = new StringWriter();
        t.transform(new DOMSource(doc), new StreamResult(w));
        // On Windows the JDK serializer writes every "\n" of a text node (e.g. the QR lines) as the platform line
        // separator "\r\n" and ignores the line-separator output property. A raw CR can only come from that (a real
        // CR in the data is escaped as an entity), and parsers turn "\r\n" back into "\n", so normalizing keeps
        // the same document and the same output on every machine.
        return w.toString().replace("\r\n", "\n");
    }

    private static Element el(Document d, Element parent, String ns, String qn, String text) {
        Element e = d.createElementNS(ns, qn);
        if (text != null) e.setTextContent(text);
        parent.appendChild(e);
        return e;
    }
}
