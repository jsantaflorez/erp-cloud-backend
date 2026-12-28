package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.service.billing.dian.DianSoapClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/**
 * FE paso 5.4: the DIAN web-service client for an environment. app.billing.dian.endpoint-override replaces the DIAN
 * URL (tests point it to a local fake); it is never set in production.
 */
@Component
public class DianClientFactory {

    private final String override;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();

    public DianClientFactory(@Value("${app.billing.dian.endpoint-override:}") String override) {
        this.override = override == null ? "" : override.trim();
    }

    public DianSoapClient client(boolean production) {
        URI endpoint = !override.isEmpty() ? URI.create(override)
                : production ? DianSoapClient.PRODUCCION : DianSoapClient.HABILITACION;
        return new DianSoapClient(endpoint, http, Duration.ofSeconds(120), Clock.systemUTC());
    }
}
