package com.erp.erp_cloud;

import com.erp.erp_cloud.dto.billing.BillingConfigDtos.CertificateView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.ResolutionView;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsRequest;
import com.erp.erp_cloud.dto.billing.BillingConfigDtos.SettingsView;
import com.erp.erp_cloud.entity.City;
import com.erp.erp_cloud.entity.Company;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.enums.BillingEnvironment;
import com.erp.erp_cloud.enums.NumberingResolutionStatus;
import com.erp.erp_cloud.enums.SalesDocumentKind;
import com.erp.erp_cloud.enums.TaxRegime;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.billing.BillingConfigService;
import com.erp.erp_cloud.service.billing.DianCredentialService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * FE paso 5.4 D: configuration of electronic invoicing per company (settings, PIN, certificate, resolutions) with the
 * local secret store. Each test creates its own companies and rolls back.
 */
@Tag("integration")
@SpringBootTest
@Transactional
class BillingConfigIntegrationTest {

    static final Path SECRETS;

    static {
        try {
            SECRETS = Files.createTempDirectory("fe-config-secrets");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.billing.secrets.provider", () -> "local");
        r.add("app.billing.secrets.local-dir", SECRETS::toString);
        r.add("app.billing.storage.provider", () -> "none");
    }

    @Autowired private BillingConfigService config;
    @Autowired private DianCredentialService credentials;
    @PersistenceContext private EntityManager em;

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Configuracion y PIN: el PIN va al almacen de secretos y nunca vuelve en la respuesta")
    void settingsAndPin() {
        long company = company("900111222");
        TenantContext.setCurrentTenant(company);
        SettingsView v = config.saveSettings(new SettingsRequest(BillingEnvironment.HABILITACION, "soft-1", "set-1", "O-13;O-15", "f@empresa.co"));
        assertThat(v.taxLevelCodes()).isEqualTo("O-13;O-15");
        assertThat(v.pinConfigured()).isFalse();
        config.savePin(" 12345 ");
        assertThat(config.settings().pinConfigured()).isTrue();
        assertThat(credentials.softwarePin()).isEqualTo("12345");
        assertThat(config.settings().toString()).doesNotContain("12345");
        assertThatThrownBy(() -> config.saveSettings(new SettingsRequest(BillingEnvironment.HABILITACION, null, null, "X-99", null)))
                .isInstanceOf(InvalidOperationException.class).hasMessageContaining("X-99");
    }

    @Test
    @DisplayName("Certificado: exige el NIT de la empresa, queda activo y el nuevo retira al anterior")
    void certificateRotation() throws Exception {
        long company = company("900222333");
        TenantContext.setCurrentTenant(company);
        CertificateView first = config.uploadCertificate(p12("9002223331", "secreta-1"), "secreta-1".toCharArray());
        assertThat(first.status()).isEqualTo(BillingCertificateStatus.ACTIVE);
        assertThat(Files.exists(SECRETS.resolve("fe-" + company + "-cert-" + first.id()))).isTrue();
        assertThat(Files.exists(SECRETS.resolve("fe-" + company + "-cert-" + first.id() + "-pw"))).isTrue();
        assertThat(credentials.activeCredential().certificate()).isNotNull();

        CertificateView second = config.uploadCertificate(p12("9002223331", "secreta-2"), "secreta-2".toCharArray());
        assertThat(config.certificates()).extracting(CertificateView::id, CertificateView::status)
                .contains(org.assertj.core.groups.Tuple.tuple(first.id(), BillingCertificateStatus.RETIRED),
                        org.assertj.core.groups.Tuple.tuple(second.id(), BillingCertificateStatus.ACTIVE));

        assertThatThrownBy(() -> config.uploadCertificate(p12("8001112221", "x-clave"), "x-clave".toCharArray()))
                .isInstanceOf(InvalidOperationException.class).hasMessageContaining("NIT");
        assertThatThrownBy(() -> config.uploadCertificate(p12("9002223331", "buena-123"), "mala-123".toCharArray()))
                .hasMessageContaining("clave incorrectos").hasMessageNotContaining("buena-123");
    }

    @Test
    @DisplayName("Resoluciones: la primera vigente queda activa, la siguiente pendiente y no se cruzan rangos")
    void resolutions() {
        long company = company("900333444");
        TenantContext.setCurrentTenant(company);
        LocalDate today = LocalDate.now();
        ResolutionView a = config.createResolution(new ResolutionRequest(SalesDocumentKind.FV, "18760000001", today,
                "SETP", 990000000L, 995000000L, today.minusDays(1), today.plusYears(2), "clave-tec"));
        assertThat(a.status()).isEqualTo(NumberingResolutionStatus.ACTIVE);
        assertThat(a.technicalKeyConfigured()).isTrue();
        ResolutionView b = config.createResolution(new ResolutionRequest(SalesDocumentKind.FV, "18760000002", today,
                "SETP", 995000001L, 996000000L, today.minusDays(1), today.plusYears(2), null));
        assertThat(b.status()).isEqualTo(NumberingResolutionStatus.PENDING);
        assertThat(b.technicalKeyConfigured()).isFalse();
        assertThat(config.saveTechnicalKey(b.id(), "otra-clave").technicalKeyConfigured()).isTrue();
        assertThatThrownBy(() -> config.createResolution(new ResolutionRequest(SalesDocumentKind.FV, "1", today,
                "SETP", 994000000L, 994500000L, today, today.plusYears(1), null))).hasMessageContaining("se cruza");
    }

    @Test
    @DisplayName("Activar exige la configuracion completa; otra empresa no ve nada de esta")
    void enableRequiresEverythingAndIsolation() throws Exception {
        long company = company("900444555");
        TenantContext.setCurrentTenant(company);
        assertThatThrownBy(() -> config.setEnabled(true, null)).hasMessageContaining("software");
        config.saveSettings(new SettingsRequest(BillingEnvironment.HABILITACION, "soft-1", "set-1", "R-99-PN", null));
        config.savePin("999");
        assertThatThrownBy(() -> config.setEnabled(true, null)).hasMessageContaining("certificado");
        config.uploadCertificate(p12("9004445551", "clave-c1"), "clave-c1".toCharArray());
        assertThatThrownBy(() -> config.setEnabled(true, null)).hasMessageContaining("resolucion");
        LocalDate today = LocalDate.now();
        config.createResolution(new ResolutionRequest(SalesDocumentKind.FV, "18760000001", today, "SETP",
                1L, 1000L, today.minusDays(1), today.plusYears(1), "tk"));
        SettingsView on = config.setEnabled(true, 77L);
        assertThat(on.invoicingEnabled()).isTrue();
        assertThat(on.enabledAt()).isNotNull();

        long other = company("900555666");
        TenantContext.setCurrentTenant(other);
        SettingsView v = config.settings();
        assertThat(v.invoicingEnabled()).isFalse();
        assertThat(v.activeCertificate()).isNull();
        assertThat(config.certificates()).isEmpty();
        assertThat(config.resolutions()).isEmpty();
    }

    // ------------------------------------------------------------------ fixtures

    private long company(String nit) {
        String s = UUID.randomUUID().toString().substring(0, 8);
        Company c = new Company();
        c.setLegalName("FE CONFIG " + s);
        c.setTaxId(nit);
        c.setVerificationDigit("1");
        c.setTaxRegime(TaxRegime.VAT_REGISTERED);
        c.setCity(em.createQuery("SELECT c FROM City c WHERE c.code = '63001'", City.class).getSingleResult());
        c.setEmail("config." + s + "@prueba.zoru");
        c.setTenantId("fe-config-" + s);
        c.setActive(true);
        em.persist(c);
        em.flush();
        return c.getId();
    }

    /** Throw-away certificate whose subject carries the NIT+DV in serialNumber, like Colombian CAs. */
    private static byte[] p12(String nitAndDv, String password) throws Exception {
        Path f = Files.createTempFile("fe-cert", ".p12");
        Files.delete(f);
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "fe", "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=EMPRESA PRUEBA SAS, SERIALNUMBER=" + nitAndDv + ", C=CO", "-storetype", "PKCS12",
                "-keystore", f.toString(), "-storepass", password, "-keypass", password)
                .redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(p.exitValue()).as(out).isZero();
        byte[] b = Files.readAllBytes(f);
        Files.delete(f);
        return b;
    }
}
