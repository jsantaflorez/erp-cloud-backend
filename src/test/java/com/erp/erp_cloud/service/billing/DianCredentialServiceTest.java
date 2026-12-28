package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.entity.BillingCertificate;
import com.erp.erp_cloud.entity.BillingSettings;
import com.erp.erp_cloud.entity.NumberingResolution;
import com.erp.erp_cloud.enums.BillingCertificateStatus;
import com.erp.erp_cloud.exception.InvalidOperationException;
import com.erp.erp_cloud.repository.BillingCertificateRepository;
import com.erp.erp_cloud.repository.BillingSettingsRepository;
import com.erp.erp_cloud.security.context.TenantContext;
import com.erp.erp_cloud.service.billing.dian.DianSigningCredential;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretException;
import com.erp.erp_cloud.service.billing.secrets.BillingSecretStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** FE paso 5.3 B: secrets are resolved only for the company of the token, and the .p12 opens from the store. */
class DianCredentialServiceTest {

    static byte[] p12;
    static String password;

    final Map<String, byte[]> stored = new HashMap<>();
    final BillingSecretStore store = new BillingSecretStore() {
        @Override
        public byte[] read(String name) {
            byte[] v = stored.get(name);
            if (v == null) throw new BillingSecretException("No existe el secreto " + name + ".", true, null);
            return v.clone();
        }

        @Override
        public void write(String name, byte[] value) {
            stored.put(name, value.clone());
        }
    };
    final BillingCertificateRepository certificates = mock(BillingCertificateRepository.class);
    final BillingSettingsRepository settings = mock(BillingSettingsRepository.class);
    DianCredentialService service;
    BillingCertificate cert;

    @BeforeAll
    static void createCertificate() throws Exception {
        Path dir = Files.createTempDirectory("fe-cred");
        password = UUID.randomUUID().toString();
        Path file = dir.resolve("c.p12");
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "fe", "-keyalg", "RSA", "-keysize", "2048", "-validity", "30",
                "-dname", "CN=EMPRESA PRUEBA SAS, C=CO", "-storetype", "PKCS12", "-keystore", file.toString(),
                "-storepass", password, "-keypass", password).redirectErrorStream(true).start();
        assertThat(p.waitFor(60, TimeUnit.SECONDS)).isTrue();
        p12 = Files.readAllBytes(file);
        Files.delete(file);
    }

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenant(7L);
        service = new DianCredentialService(store, certificates, settings);
        service.clock = Clock.fixed(Instant.parse("2026-12-28T15:00:00Z"), ZoneId.of("America/Bogota"));
        cert = new BillingCertificate();
        cert.setCompanyId(7L);
        cert.setSecretName("fe-7-cert-3");
        cert.setStatus(BillingCertificateStatus.ACTIVE);
        cert.setValidTo(LocalDateTime.of(2027, 12, 24, 12, 0));
        when(certificates.findFirstByCompanyIdAndStatus(7L, BillingCertificateStatus.ACTIVE)).thenReturn(Optional.of(cert));
        store.write("fe-7-cert-3", p12);
        store.write("fe-7-cert-3-pw", password.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("Abre el certificado activo de la empresa del token desde el almacen de secretos")
    void activeCredential_ok() {
        DianSigningCredential c = service.activeCredential();
        assertThat(c.certificate().getSubjectX500Principal().getName()).contains("EMPRESA PRUEBA SAS");
    }

    @Test
    @DisplayName("Un nombre de secreto de otra empresa se rechaza antes de leerlo")
    void otherCompanySecret_rejected() {
        cert.setSecretName("fe-8-cert-3");
        stored.put("fe-8-cert-3", p12);
        assertThatThrownBy(() -> service.activeCredential()).hasMessageContaining("no pertenece");
    }

    @Test
    @DisplayName("Sin certificado activo, vencido o sin secreto: errores con codigo y sin datos sensibles")
    void missingOrExpired() {
        cert.setValidTo(LocalDateTime.of(2026, 12, 1, 0, 0));
        assertThatThrownBy(() -> service.activeCredential())
                .isInstanceOf(InvalidOperationException.class).hasMessageContaining("vencido");

        cert.setValidTo(LocalDateTime.of(2027, 12, 24, 12, 0));
        stored.remove("fe-7-cert-3-pw");
        assertThatThrownBy(() -> service.activeCredential())
                .isInstanceOf(InvalidOperationException.class).hasMessageContaining("fe-7-cert-3-pw")
                .hasMessageNotContaining(password);

        when(certificates.findFirstByCompanyIdAndStatus(7L, BillingCertificateStatus.ACTIVE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.activeCredential())
                .isInstanceOf(InvalidOperationException.class).hasMessageContaining("no tiene certificado");
    }

    @Test
    @DisplayName("PIN y clave tecnica: solo de la empresa actual")
    void pinAndTechnicalKey() {
        BillingSettings s = new BillingSettings();
        s.setCompanyId(7L);
        s.setSoftwarePinSecret("fe-7-pin");
        when(settings.findById(7L)).thenReturn(Optional.of(s));
        store.write("fe-7-pin", "12345\n".getBytes(StandardCharsets.UTF_8));
        assertThat(service.softwarePin()).isEqualTo("12345");

        NumberingResolution r = new NumberingResolution();
        r.setCompanyId(7L);
        r.setTechnicalKeySecret("fe-7-tk-12");
        store.write("fe-7-tk-12", "clave-tec".getBytes(StandardCharsets.UTF_8));
        assertThat(service.technicalKey(r)).isEqualTo("clave-tec");

        NumberingResolution other = new NumberingResolution();
        other.setCompanyId(8L);
        other.setTechnicalKeySecret("fe-8-tk-1");
        assertThatThrownBy(() -> service.technicalKey(other)).hasMessageContaining("no pertenece");
    }
}
