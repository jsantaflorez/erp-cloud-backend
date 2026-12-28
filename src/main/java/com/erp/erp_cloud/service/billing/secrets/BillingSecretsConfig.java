package com.erp.erp_cloud.service.billing.secrets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;

/**
 * FE paso 5.3 B: which secret store the backend uses.
 * app.billing.secrets.provider = none (default: electronic invoicing not configured), gcp (cloud) or local (dev).
 */
@Configuration
public class BillingSecretsConfig {

    @Bean
    public BillingSecretStore billingSecretStore(
            @Value("${app.billing.secrets.provider:none}") String provider,
            @Value("${app.billing.secrets.gcp-project:}") String gcpProject,
            @Value("${app.billing.secrets.local-dir:}") String localDir) {
        return switch (provider.trim().toLowerCase()) {
            case "gcp" -> new GcpSecretManagerStore(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                    GcpSecretManagerStore.METADATA, GcpSecretManagerStore.API, gcpProject, Clock.systemUTC());
            case "local" -> {
                if (localDir.isBlank()) throw new IllegalStateException("app.billing.secrets.local-dir es obligatorio con provider=local");
                yield new LocalDirectorySecretStore(Path.of(localDir));
            }
            case "none" -> new BillingSecretStore() {
                @Override
                public byte[] read(String name) {
                    throw new BillingSecretException("La facturacion electronica no esta configurada en este servidor.", false, null);
                }

                @Override
                public void write(String name, byte[] value) {
                    throw new BillingSecretException("La facturacion electronica no esta configurada en este servidor.", false, null);
                }
            };
            default -> throw new IllegalStateException("app.billing.secrets.provider desconocido: " + provider);
        };
    }
}
