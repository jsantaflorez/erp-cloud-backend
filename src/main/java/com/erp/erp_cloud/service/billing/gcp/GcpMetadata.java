package com.erp.erp_cloud.service.billing.gcp;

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
import java.util.Map;

/**
 * FE: access token and project id of the Cloud Run service account, from the Google metadata server (it only exists
 * inside Google Cloud). Shared by the Secret Manager and Cloud Storage clients, which use the REST APIs directly so
 * no Google client library is added to the build. The token is cached and renewed one minute before it expires.
 */
public class GcpMetadata {

    public static final URI SERVER = URI.create("http://metadata.google.internal");

    private final HttpClient http;
    private final URI server;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    private volatile String projectId;
    private String token;
    private Instant tokenExpires = Instant.EPOCH;

    public GcpMetadata(HttpClient http, URI server, String projectId, Clock clock) {
        this.http = http;
        this.server = server;
        this.projectId = (projectId == null || projectId.isBlank()) ? null : projectId.trim();
        this.clock = clock;
    }

    public String projectId() {
        if (projectId == null) projectId = get("/computeMetadata/v1/project/project-id").trim();
        return projectId;
    }

    public synchronized String token() {
        if (token == null || clock.instant().isAfter(tokenExpires)) {
            Map<?, ?> t = json.readValue(get("/computeMetadata/v1/instance/service-accounts/default/token"), Map.class);
            Object access = t.get("access_token");
            if (access == null || access.toString().isEmpty()) {
                throw new GcpException("El servidor de metadatos no entrego token.", 0, null);
            }
            token = access.toString();
            long expiresIn = t.get("expires_in") instanceof Number n ? n.longValue() : 0L;
            tokenExpires = clock.instant().plusSeconds(Math.max(0, expiresIn - 60));
        }
        return token;
    }

    private String get(String path) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(server + path))
                    .header("Metadata-Flavor", "Google").timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (r.statusCode() != 200) throw new GcpException("Servidor de metadatos HTTP " + r.statusCode() + ".", r.statusCode(), null);
            return r.body();
        } catch (IOException e) {
            throw new GcpException("Sin servidor de metadatos (solo existe en Google Cloud).", 0, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GcpException("Consulta de metadatos interrumpida.", 0, e);
        }
    }

    /** Failure talking to Google (metadata, network). Messages never carry tokens or payloads. */
    public static class GcpException extends RuntimeException {
        private final int httpStatus;

        public GcpException(String message, int httpStatus, Throwable cause) {
            super(message, cause);
            this.httpStatus = httpStatus;
        }

        public int getHttpStatus() {
            return httpStatus;
        }
    }
}
