package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.dto.billing.BillingConfigDtos.CertificateView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsView;
import com.erp.erp_cloud.entity.BillingCertificate;
import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingCertificateRepository;
import com.erp.erp_cloud.repository.BillingSettingsRepository;
import com.erp.erp_cloud.repository.CompanyRepository;
import com.erp.erp_cloud.repository.FiscalResponsibilityRepository;
import com.erp.erp_cloud.repository.NumberingResolutionRepository;
import com.erp.erp_cloud.service.base.TenantAwareService;
import com.erp.erp_cloud.service.billing.dian.DianSigningCredential;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretNames;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.security.auth.x500.X500Principal;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * FE paso 5.4 D: electronic-invoicing configuration of the company of the token: settings, software PIN, signing
 * certificate and numbering resolutions with their technical key. Secret VALUES go only to the secret store; the
 * database keeps names (design 5.2). Nothing here returns a secret.
 */
@Service
@RequiredArgsConstructor
public class BillingConfigService extends TenantAwareService {

    static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    private final BillingSettingsRepository settingsRepository;
    private final BillingCertificateRepository certificates;
    private final NumberingResolutionRepository resolutions;
    private final FiscalResponsibilityRepository responsibilities;
    private final CompanyRepository companies;
    private final BillingSecretStore secrets;
    /** Colombian time. Not a constructor argument: tests replace it. */
    Clock clock = Clock.system(BOGOTA);

    // ------------------------------------------------------------------ settings

    @Transactional(readOnly = true)
    public SettingsView settings() {
        long companyId = currentTenantId();
        BillingSettings s = settingsRepository.findById(companyId).orElse(null);
        CertificateView cert = certificates.findFirstByCompanyIdAndStatus(companyId, BillingCertificateStatus.ACTIVE)
                .map(BillingConfigService::view).orElse(null);
        long activeResolutions = resolutions.findByCompanyIdOrderByDocKindAscPrefixAscRangeFromAsc(companyId).stream()
                .filter(r -> r.getStatus() == NumberingResolutionStatus.ACTIVE).count();
        if (s == null) {
            return new SettingsView(BillingEnvironment.HABILITACION, null, null, null, null, false, null, false, cert, activeResolutions);
        }
        return new SettingsView(s.getEnvironment(), s.getSoftwareId(), s.getTestSetId(), s.getTaxLevelCodes(),
                s.getSenderEmail(), s.isInvoicingEnabled(), s.getEnabledAt(), s.getSoftwarePinSecret() != null, cert,
                activeResolutions);
    }

    @Transactional
    public SettingsView saveSettings(SettingsRequest req) {
        long companyId = currentTenantId();
        Set<String> valid = new HashSet<>();
        responsibilities.findByCountryIso2AndActiveTrueOrderByCode("CO").forEach(r -> valid.add(r.getCode()));
        for (String code : req.taxLevelCodes().split(";")) {
            if (!valid.isEmpty() && !valid.contains(code)) {
                throw new InvalidOperationException("Responsabilidad fiscal desconocida: " + code + ".", "BILLING_TAX_LEVEL_UNKNOWN");
            }
        }
        BillingSettings s = settingsOrNew(companyId);
        if (s.isInvoicingEnabled() && s.getEnvironment() != req.environment()) {
            throw new InvalidOperationException("Desactive la facturacion antes de cambiar de ambiente.", "BILLING_ENV_CHANGE_ENABLED");
        }
        s.setEnvironment(req.environment());
        s.setSoftwareId(trim(req.softwareId()));
        s.setTestSetId(trim(req.testSetId()));
        s.setTaxLevelCodes(req.taxLevelCodes().trim());
        s.setSenderEmail(trim(req.senderEmail()));
        settingsRepository.save(s);
        return settings();
    }

    @Transactional
    public void savePin(String pin) {
        long companyId = currentTenantId();
        String name = BillingSecretNames.softwarePin(companyId);
        secrets.write(name, pin.trim().getBytes(StandardCharsets.UTF_8));
        BillingSettings s = settingsOrNew(companyId);
        s.setSoftwarePinSecret(name);
        settingsRepository.save(s);
    }

    /** Turns invoicing on only when everything the DIAN needs is in place; off is always allowed. */
    @Transactional
    public SettingsView setEnabled(boolean enabled, Long userId) {
        long companyId = currentTenantId();
        BillingSettings s = settingsOrNew(companyId);
        if (enabled) {
            if (s.getSoftwareId() == null) fail("Falta el identificador del software.", "BILLING_SOFTWARE_ID_MISSING");
            if (s.getSoftwarePinSecret() == null) fail("Falta el PIN del software.", "BILLING_PIN_MISSING");
            if (s.getTaxLevelCodes() == null) fail("Faltan las responsabilidades fiscales del emisor.", "BILLING_ISSUER_TAX_LEVEL_MISSING");
            // TestSetId is optional: with it, habilitacion sends go to the company's test set; without it (set
            // already accepted), each document is validated on its own (SendBillSync).
            if (certificates.findFirstByCompanyIdAndStatus(companyId, BillingCertificateStatus.ACTIVE).isEmpty()) {
                fail("Falta el certificado digital activo.", "BILLING_CERTIFICATE_MISSING");
            }
            boolean invoiceResolution = resolutions.findByCompanyIdOrderByDocKindAscPrefixAscRangeFromAsc(companyId).stream()
                    .anyMatch(r -> r.getDocKind() == SalesDocumentKind.FV && r.getStatus() == NumberingResolutionStatus.ACTIVE
                            && r.getTechnicalKeySecret() != null);
            if (!invoiceResolution) fail("Falta una resolucion de factura activa con clave tecnica.", "BILLING_RESOLUTION_MISSING");
            if (!s.isInvoicingEnabled()) {
                s.setEnabledAt(LocalDateTime.now(clock));
                s.setEnabledBy(userId);
            }
        }
        s.setInvoicingEnabled(enabled);
        settingsRepository.save(s);
        return settings();
    }

    // ------------------------------------------------------------------ certificate

    /**
     * Validates the .p12 (opens with the password, not expired, issued to the company's NIT -- rule ZE03), stores file
     * and password as secrets and makes it the ACTIVE certificate, retiring the previous one (overlapping rotation:
     * the new one is loaded before the old one expires). The caller wipes the buffers.
     */
    @Transactional
    public CertificateView uploadCertificate(byte[] p12, char[] password) {
        long companyId = currentTenantId();
        Company company = companies.findById(companyId).orElseThrow();
        X509Certificate cert = DianSigningCredential.fromPkcs12(p12, password).certificate();
        LocalDateTime from = LocalDateTime.ofInstant(cert.getNotBefore().toInstant(), BOGOTA);
        LocalDateTime to = LocalDateTime.ofInstant(cert.getNotAfter().toInstant(), BOGOTA);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!to.isAfter(now)) fail("El certificado esta vencido.", "BILLING_CERTIFICATE_EXPIRED");
        String nit = company.getTaxId() == null ? "" : company.getTaxId().replaceAll("\\D", "");
        if (nit.isEmpty() || !readableSubject(cert).replaceAll("[^0-9 ]", " ").matches(".*\\b" + nit + "\\d?\\b.*")) {
            fail("El certificado no esta a nombre del NIT de la empresa (" + nit + ").", "BILLING_CERTIFICATE_NIT_MISMATCH");
        }

        BillingCertificate row = new BillingCertificate();
        row.setCompanyId(companyId);
        row.setSecretName("pendiente");
        row.setSubject(cut(cert.getSubjectX500Principal().getName(X500Principal.RFC2253), 500));
        row.setIssuer(cut(cert.getIssuerX500Principal().getName(X500Principal.RFC2253), 500));
        row.setSerialNumber(cut(cert.getSerialNumber().toString(16), 100));
        row.setValidFrom(from);
        row.setValidTo(to);
        row.setStatus(BillingCertificateStatus.PENDING);
        row = certificates.saveAndFlush(row);

        String name = BillingSecretNames.certificate(companyId, row.getId());
        secrets.write(name, p12);
        byte[] pw = new String(password).getBytes(StandardCharsets.UTF_8);
        try {
            secrets.write(BillingSecretNames.certificatePassword(name), pw);
        } finally {
            Arrays.fill(pw, (byte) 0);
        }
        row.setSecretName(name);

        // Retire the current ACTIVE first (unique active marker), then activate the new one.
        certificates.findFirstByCompanyIdAndStatus(companyId, BillingCertificateStatus.ACTIVE).ifPresent(old -> {
            old.setStatus(BillingCertificateStatus.RETIRED);
            old.setRetiredAt(now);
            certificates.saveAndFlush(old);
        });
        row.setStatus(BillingCertificateStatus.ACTIVE);
        row.setActivatedAt(now);
        return view(certificates.saveAndFlush(row));
    }

    @Transactional(readOnly = true)
    public List<CertificateView> certificates() {
        return certificates.findByCompanyIdOrderByValidToDesc(currentTenantId()).stream().map(BillingConfigService::view).toList();
    }

    // ------------------------------------------------------------------ resolutions

    @Transactional
    public ResolutionView createResolution(ResolutionRequest req) {
        long companyId = currentTenantId();
        String prefix = req.prefix() == null ? "" : req.prefix().trim();
        String number = req.resolutionNumber() == null || req.resolutionNumber().isBlank() ? null : req.resolutionNumber().trim();
        // The DIAN authorizes the numbering of invoices only; credit/debit notes use the company's own consecutive.
        if (number == null && req.docKind() == SalesDocumentKind.FV) {
            fail("El numero de resolucion es obligatorio para facturas.", "BILLING_RESOLUTION_NUMBER_REQUIRED");
        }
        if (req.rangeFrom() > req.rangeTo()) fail("El rango inicial no puede ser mayor que el final.", "BILLING_RESOLUTION_RANGE");
        if (req.validFrom().isAfter(req.validTo())) fail("La vigencia inicial no puede ser posterior a la final.", "BILLING_RESOLUTION_DATES");
        if (req.validTo().isBefore(LocalDate.now(clock))) fail("La resolucion ya esta vencida.", "BILLING_RESOLUTION_EXPIRED");
        if (resolutions.existsOverlap(companyId, req.docKind(), prefix, req.rangeFrom(), req.rangeTo(), -1L)) {
            fail("El rango se cruza con otra resolucion del mismo tipo y prefijo.", "BILLING_RESOLUTION_OVERLAP");
        }
        boolean hasActive = resolutions.findByCompanyIdAndDocKindAndStatusOrderByValidFromAscRangeFromAsc(
                companyId, req.docKind(), NumberingResolutionStatus.ACTIVE).stream().anyMatch(r -> prefix.equals(r.getPrefix()));

        NumberingResolution r = new NumberingResolution();
        r.setCompanyId(companyId);
        r.setDocKind(req.docKind());
        r.setResolutionNumber(number);
        r.setResolutionDate(req.resolutionDate());
        r.setPrefix(prefix);
        r.setRangeFrom(req.rangeFrom());
        r.setRangeTo(req.rangeTo());
        r.setNextNo(req.rangeFrom());
        r.setValidFrom(req.validFrom());
        r.setValidTo(req.validTo());
        // A resolution already in force becomes ACTIVE when there is none; otherwise it waits as PENDING (design 4.1).
        boolean inForce = !req.validFrom().isAfter(LocalDate.now(clock));
        r.setStatus(!hasActive && inForce ? NumberingResolutionStatus.ACTIVE : NumberingResolutionStatus.PENDING);
        r = resolutions.saveAndFlush(r);
        if (req.technicalKey() != null && !req.technicalKey().isBlank()) {
            String name = BillingSecretNames.technicalKey(companyId, r.getId());
            secrets.write(name, req.technicalKey().trim().getBytes(StandardCharsets.UTF_8));
            r.setTechnicalKeySecret(name);
        }
        return view(resolutions.save(r));
    }

    @Transactional
    public ResolutionView saveTechnicalKey(Long resolutionId, String technicalKey) {
        long companyId = currentTenantId();
        NumberingResolution r = resolutions.findByIdAndCompanyId(resolutionId, companyId)
                .orElseThrow(() -> new InvalidOperationException("Resolucion no encontrada.", "BILLING_RESOLUTION_NOT_FOUND"));
        if (technicalKey == null || technicalKey.isBlank()) fail("La clave tecnica es obligatoria.", "BILLING_TECHNICAL_KEY_MISSING");
        String name = BillingSecretNames.technicalKey(companyId, r.getId());
        secrets.write(name, technicalKey.trim().getBytes(StandardCharsets.UTF_8));
        r.setTechnicalKeySecret(name);
        return view(resolutions.save(r));
    }

    @Transactional(readOnly = true)
    public List<ResolutionView> resolutions() {
        return resolutions.findByCompanyIdOrderByDocKindAscPrefixAscRangeFromAsc(currentTenantId()).stream()
                .map(BillingConfigService::view).toList();
    }

    // ------------------------------------------------------------------ helpers

    private BillingSettings settingsOrNew(long companyId) {
        return settingsRepository.findById(companyId).orElseGet(() -> {
            BillingSettings s = new BillingSettings();
            s.setCompanyId(companyId);
            return s;
        });
    }

    /** Subject with readable names for serialNumber (2.5.4.5), where Colombian CAs put the NIT. */
    static String readableSubject(X509Certificate cert) {
        return cert.getSubjectX500Principal().getName(X500Principal.RFC1779,
                Map.of("2.5.4.5", "SERIALNUMBER", "2.5.4.20", "TELEPHONE", "1.3.6.1.4.1.4710.1.3.2", "NIT"));
    }

    static CertificateView view(BillingCertificate c) {
        return new CertificateView(c.getId(), c.getSubject(), c.getIssuer(), c.getSerialNumber(), c.getValidFrom(),
                c.getValidTo(), c.getStatus(), c.getActivatedAt(), c.getRetiredAt());
    }

    static ResolutionView view(NumberingResolution r) {
        return new ResolutionView(r.getId(), r.getDocKind(), r.getResolutionNumber(), r.getResolutionDate(), r.getPrefix(),
                r.getRangeFrom(), r.getRangeTo(), r.getNextNo(), r.getValidFrom(), r.getValidTo(), r.getStatus(),
                r.getTechnicalKeySecret() != null);
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static void fail(String message, String code) {
        throw new InvalidOperationException(message, code);
    }
}
