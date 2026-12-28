package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.BillingCertificate;
import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingCertificateRepository;
import com.erp.erp_cloud.repository.BillingSettingsRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import com.erp.erp_cloud.service.billing.dian.DianSigningCredential;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretException;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretNames;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;

/**
 * FE paso 5.3 B: resolves, for the company of the token (TenantContext) and only for it, the secrets needed to sign
 * and send: active certificate (+ password), software PIN and technical key of a resolution. Every secret name is
 * checked to belong to that company before it is read (design 5.2). The .p12 bytes and password are wiped right
 * after the credential is built.
 */
@Service
@RequiredArgsConstructor
public class DianCredentialService extends TenantAwareService {

    private final BillingSecretStore secrets;
    private final BillingCertificateRepository certificates;
    private final BillingSettingsRepository settingsRepository;
    /** Colombian time (certificate dates are stored in local time). Not a constructor argument: tests replace it. */
    Clock clock = Clock.system(ZoneId.of("America/Bogota"));

    public DianSigningCredential activeCredential() {
        long companyId = currentTenantId();
        BillingCertificate cert = certificates.findFirstByCompanyIdAndStatus(companyId, BillingCertificateStatus.ACTIVE)
                .orElseThrow(() -> new InvalidOperationException(
                        "La empresa no tiene certificado digital activo.", "BILLING_CERTIFICATE_MISSING"));
        if (cert.getValidTo() != null && cert.getValidTo().isBefore(LocalDateTime.now(clock))) {
            throw new InvalidOperationException("El certificado digital de la empresa esta vencido.", "BILLING_CERTIFICATE_EXPIRED");
        }
        String name = cert.getSecretName();
        BillingSecretNames.requireOwned(companyId, name);
        byte[] p12 = null;
        byte[] pwBytes = null;
        char[] pw = null;
        try {
            p12 = read(name);
            pwBytes = read(BillingSecretNames.certificatePassword(name));
            CharBuffer cb = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(pwBytes));
            pw = Arrays.copyOf(cb.array(), cb.limit());
            Arrays.fill(cb.array(), '\0');
            return DianSigningCredential.fromPkcs12(p12, pw);
        } finally {
            if (p12 != null) Arrays.fill(p12, (byte) 0);
            if (pwBytes != null) Arrays.fill(pwBytes, (byte) 0);
            if (pw != null) Arrays.fill(pw, '\0');
        }
    }

    /** Software PIN (needed for the SoftwareSecurityCode). Returned as String: the XML builder concatenates it. */
    public String softwarePin() {
        long companyId = currentTenantId();
        BillingSettings s = settingsRepository.findById(companyId)
                .orElseThrow(() -> new InvalidOperationException(
                        "La empresa no tiene configurada la facturacion electronica.", "BILLING_NOT_CONFIGURED"));
        return text(companyId, s.getSoftwarePinSecret(), "BILLING_PIN_MISSING", "La empresa no tiene PIN del software.");
    }

    /** Technical key (clave tecnica) of the numbering resolution, needed for the CUFE. */
    public String technicalKey(NumberingResolution resolution) {
        long companyId = currentTenantId();
        if (!resolution.getCompanyId().equals(companyId)) {
            throw new InvalidOperationException("La resolucion no pertenece a la empresa actual.", "BILLING_FORBIDDEN");
        }
        return text(companyId, resolution.getTechnicalKeySecret(), "BILLING_TECHNICAL_KEY_MISSING",
                "La resolucion de numeracion no tiene clave tecnica.");
    }

    private String text(long companyId, String name, String code, String missing) {
        if (name == null || name.isBlank()) throw new InvalidOperationException(missing, code);
        BillingSecretNames.requireOwned(companyId, name);
        byte[] b = read(name);
        try {
            return new String(b, StandardCharsets.UTF_8).trim();
        } finally {
            Arrays.fill(b, (byte) 0);
        }
    }

    private byte[] read(String name) {
        try {
            return secrets.read(name);
        } catch (BillingSecretException e) {
            throw new InvalidOperationException(e.isNotFound()
                    ? "Falta un dato secreto de facturacion electronica (" + name + "). Configurelo de nuevo."
                    : "No se pudo leer un dato secreto de facturacion electronica.", "BILLING_SECRET_UNAVAILABLE");
        }
    }
}
