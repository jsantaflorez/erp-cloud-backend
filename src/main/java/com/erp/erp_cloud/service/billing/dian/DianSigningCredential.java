package com.erp.erp_cloud.service.billing.dian;

import java.io.ByteArrayInputStream;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * FE paso 5.2: private key + certificate chain of the issuer's digital certificate (.p12/.pfx).
 * Built in memory from the bytes and password that the caller resolves from Secret Manager; nothing is written
 * to disk and the password is never kept.
 *
 * Sensitive buffers: {@link #fromPkcs12} neither copies nor keeps the {@code p12} bytes or the {@code password};
 * they belong to the caller, who must wipe them ({@code Arrays.fill}) in a {@code finally} right after this call
 * (the Secret Manager loader of paso 5.3 does it). The private key itself has to live while documents are signed.
 * No class of this package logs; error messages never include the password, the certificate or the XML.
 */
public record DianSigningCredential(PrivateKey key, List<X509Certificate> chain) {

    public DianSigningCredential {
        if (key == null || chain == null || chain.isEmpty()) {
            throw new IllegalArgumentException("El certificado no tiene llave privada o cadena.");
        }
        chain = List.copyOf(chain);
    }

    public X509Certificate certificate() {
        return chain.get(0);
    }

    public static DianSigningCredential fromPkcs12(byte[] p12, char[] password) {
        try {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            ks.load(new ByteArrayInputStream(p12), password);
            for (String alias : Collections.list(ks.aliases())) {
                if (ks.isKeyEntry(alias)) {
                    List<X509Certificate> chain = new ArrayList<>();
                    for (Certificate c : ks.getCertificateChain(alias)) chain.add((X509Certificate) c);
                    return new DianSigningCredential((PrivateKey) ks.getKey(alias, password), chain);
                }
            }
            throw new IllegalArgumentException("El certificado no tiene llave privada.");
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            // Wrong password or corrupt file: never echo the password, only the kind of failure.
            throw new IllegalArgumentException("No se pudo abrir el certificado (archivo o clave incorrectos).", e);
        }
    }
}
