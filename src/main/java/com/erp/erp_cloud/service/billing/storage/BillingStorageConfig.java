package com.erp.erp_cloud.service.billing.storage;

import com.erp.erp_cloud.service.billing.gcp.GcpMetadata;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;

/**
 * FE: where billing files are stored. app.billing.storage.provider = none (default: electronic invoicing not
 * configured), gcs (cloud, with app.billing.storage.bucket) or local (dev, with app.billing.storage.local-dir).
 */
@Configuration
public class BillingStorageConfig {

    @Bean
    public BillingStorage billingStorage(
            @Value("${app.billing.storage.provider:none}") String provider,
            @Value("${app.billing.storage.bucket:}") String bucket,
            @Value("${app.billing.storage.local-dir:}") String localDir,
            @Value("${app.billing.secrets.gcp-project:}") String gcpProject) {
        return switch (provider.trim().toLowerCase()) {
            case "gcs" -> {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
                yield new GcsBillingStorage(http, GcsBillingStorage.API, bucket,
                        new GcpMetadata(http, GcpMetadata.SERVER, gcpProject, Clock.systemUTC()));
            }
            case "local" -> {
                if (localDir.isBlank()) throw new IllegalStateException("app.billing.storage.local-dir es obligatorio con provider=local");
                yield new LocalDirectoryBillingStorage(Path.of(localDir));
            }
            case "none" -> new BillingStorage() {
                @Override
                public void put(long companyId, String path, byte[] content, String contentType) {
                    throw new BillingStorageException("La facturacion electronica no esta configurada en este servidor.", false, null);
                }

                @Override
                public byte[] get(long companyId, String path) {
                    throw new BillingStorageException("La facturacion electronica no esta configurada en este servidor.", false, null);
                }
            };
            default -> throw new IllegalStateException("app.billing.storage.provider desconocido: " + provider);
        };
    }
}
