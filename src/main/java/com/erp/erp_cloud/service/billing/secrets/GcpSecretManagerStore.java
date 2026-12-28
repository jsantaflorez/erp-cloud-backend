package com.erp.erp_cloud.service.billing.secrets;

import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.zip.CRC32C;

/**
 * FE paso 5.3 B: Google Secret Manager through its REST API (v1), with the access token of the Cloud Run service
 * account taken from the metadata server. No client library: only java.net.http, so nothing new is added to the
 * build. Every payload carries and is checked against its CRC32C.
 *
 * Permissions needed by the backend service account (paso 5.6, when FE is deployed):
 * roles/secretmanager.secretAccessor to read, and to create secrets/versions roles/secretmanager.secretVersionAdder
 * plus secretmanager.secrets.create (e.g. a custom role), never roles/owner.
 *
 * Nothing is logged; messages carry the secret name and HTTP status only.
 */
public class GcpSecretManagerStore implements BillingSecretStore {

    public static final URI METADATA = URI.create("http://metadata.google.internal");
    public static final URI API = URI.create("https://secretmanager.googleapis.com");

    private final HttpClient http;
    private final URI metadata;
    private final URI api;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    private volatile String projectId;
    private volatile String token;
    private volatile Instant tokenExpires = Instant.EPOCH;

    public GcpSecretManagerStore(HttpClient http, URI metadata, URI api, String projectId, Clock clock) {
        this.http = http;
        this.metadata = metadata;
        this.api = api;
        this.projectId = (projectId == null || projectId.isBlank()) ? null : projectId.trim();
        this.clock = clock;
    }

    @Override
    public byte[] read(String name) {
        BillingSecretNames.requireValid(name);
        HttpResponse<String> r = send(HttpRequest.newBuilder(secretUri(name, "/versions/latest:access")).GET(), name);
        if (r.statusCode() == 404) throw new BillingSecretException("No existe el secreto " + name + ".", true, null);
        requireOk(r, "leer", name);
        Map<?, ?> payload = (Map<?, ?>) json.readValue(r.body(), Map.class).get("payload");
        if (payload == null || payload.get("data") == null) {
            throw new BillingSecretException("El secreto " + name + " llego sin contenido.", false, null);
        }
        byte[] data = Base64.getDecoder().decode(String.valueOf(payload.get("data")));
        String crc = payload.get("dataCrc32c") == null ? "" : String.valueOf(payload.get("dataCrc32c"));
        if (!crc.isEmpty() && Long.parseLong(crc) != crc32c(data)) {
            throw new BillingSecretException("El secreto " + name + " llego danado (CRC32C).", false, null);
        }
        return data;
    }

    @Override
    public void write(String name, byte[] value) {
        BillingSecretNames.requireValid(name);
        String company = name.substring(3, name.indexOf('-', 3));
        String create = "{\"replication\":{\"automatic\":{}},\"labels\":{\"app\":\"zoru-fe\",\"company\":\"" + company + "\"}}";
        HttpResponse<String> c = send(HttpRequest.newBuilder(URI.create(base() + "/secrets?secretId=" + name))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(create)), name);
        if (c.statusCode() != 409) requireOk(c, "crear", name);
        String add = "{\"payload\":{\"data\":\"" + Base64.getEncoder().encodeToString(value)
                + "\",\"dataCrc32c\":\"" + crc32c(value) + "\"}}";
        HttpResponse<String> v = send(HttpRequest.newBuilder(secretUri(name, ":addVersion"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(add)), name);
        requireOk(v, "guardar", name);
    }

    // ------------------------------------------------------------------ helpers

    private URI secretUri(String name, String suffix) {
        return URI.create(base() + "/secrets/" + name + suffix);
    }

    private String base() {
        return api + "/v1/projects/" + project();
    }

    private HttpResponse<String> send(HttpRequest.Builder b, String name) {
        try {
            return http.send(b.header("Authorization", "Bearer " + token()).timeout(Duration.ofSeconds(20)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new BillingSecretException("Secret Manager no respondio para " + name + ".", false, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BillingSecretException("Lectura del secreto " + name + " interrumpida.", false, e);
        }
    }

    private static void requireOk(HttpResponse<String> r, String action, String name) {
        if (r.statusCode() / 100 != 2) {
            throw new BillingSecretException("No se pudo " + action + " el secreto " + name + " (HTTP " + r.statusCode() + ").", false, null);
        }
    }

    private String project() {
        if (projectId == null) projectId = metadataGet("/computeMetadata/v1/project/project-id").trim();
        return projectId;
    }

    private synchronized String token() {
        if (token == null || clock.instant().isAfter(tokenExpires)) {
            Map<?, ?> t = json.readValue(metadataGet("/computeMetadata/v1/instance/service-accounts/default/token"), Map.class);
            Object access = t.get("access_token");
            if (access == null || access.toString().isEmpty()) {
                throw new BillingSecretException("El servidor de metadatos no entrego token.", false, null);
            }
            token = access.toString();
            long expiresIn = t.get("expires_in") instanceof Number n ? n.longValue() : 0L;
            // Renew one minute before it expires.
            tokenExpires = clock.instant().plusSeconds(Math.max(0, expiresIn - 60));
        }
        return token;
    }

    private String metadataGet(String path) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(metadata + path))
                    .header("Metadata-Flavor", "Google").timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) {
                throw new BillingSecretException("Servidor de metadatos HTTP " + r.statusCode() + ".", false, null);
            }
            return r.body();
        } catch (IOException e) {
            throw new BillingSecretException("Sin servidor de metadatos (solo existe en Google Cloud).", false, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BillingSecretException("Consulta de metadatos interrumpida.", false, e);
        }
    }

    static long crc32c(byte[] data) {
        CRC32C c = new CRC32C();
        c.update(data);
        return c.getValue();
    }
}
