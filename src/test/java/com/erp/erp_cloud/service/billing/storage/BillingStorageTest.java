package com.erp.erp_cloud.service.billing.storage;

import com.erp.erp_cloud.service.billing.gcp.GcpMetadata;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE: billing file storage (local folder and Cloud Storage JSON API against a local fake). */
class BillingStorageTest {

    static final String PATH = "company/7/2026/12/55/fv0900692653000260000000A.xml";
    static final byte[] XML = "<Invoice>Quind\u00edo</Invoice>".getBytes(StandardCharsets.UTF_8);

    @Test
    @DisplayName("Carpeta local: guarda una vez, no sobrescribe, lee y solo dentro de la empresa")
    void local(@TempDir Path dir) {
        LocalDirectoryBillingStorage s = new LocalDirectoryBillingStorage(dir);
        s.put(7, PATH, XML, "application/xml");
        assertThat(s.get(7, PATH)).isEqualTo(XML);
        assertThatThrownBy(() -> s.put(7, PATH, new byte[]{1}, "application/xml")).hasMessageContaining("ya existe");
        assertThatThrownBy(() -> s.get(8, PATH)).hasMessageContaining("no pertenece");
        assertThatThrownBy(() -> s.get(7, "company/7/2026/12/55/otro.xml"))
                .isInstanceOf(BillingStorageException.class)
                .satisfies(e -> assertThat(((BillingStorageException) e).isNotFound()).isTrue());
    }

    HttpServer server;
    final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    volatile boolean corrupt;
    GcsBillingStorage gcs;

    @BeforeEach
    void startFake() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/computeMetadata/v1/", ex -> reply(ex, 200,
                ex.getRequestURI().getPath().endsWith("/token") ? "{\"access_token\":\"tok-1\",\"expires_in\":3599}" : "zoru-produccion"));
        server.createContext("/upload/storage/v1/b/zoru-fe/o", ex -> {
            assertThat(ex.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer tok-1");
            String query = URLDecoder.decode(ex.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
            assertThat(query).contains("ifGenerationMatch=0").contains("uploadType=media");
            String name = query.substring(query.indexOf("name=") + 5);
            byte[] body = ex.getRequestBody().readAllBytes();
            if (objects.putIfAbsent(name, body) != null) {
                reply(ex, 412, "{}");
                return;
            }
            String crc = corrupt ? "AAAAAA==" : GcsBillingStorage.crc32cBase64(body);
            reply(ex, 200, "{\"name\":\"" + name + "\",\"crc32c\":\"" + crc + "\"}");
        });
        server.createContext("/storage/v1/b/zoru-fe/o/", ex -> {
            String name = URLDecoder.decode(ex.getRequestURI().getRawPath().substring("/storage/v1/b/zoru-fe/o/".length()), StandardCharsets.UTF_8);
            byte[] b = objects.get(name);
            if (b == null) {
                reply(ex, 404, "{}");
                return;
            }
            ex.getResponseHeaders().add("x-goog-hash", "crc32c=" + (corrupt ? "AAAAAA==" : GcsBillingStorage.crc32cBase64(b)) + ",md5=xx");
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        HttpClient http = HttpClient.newHttpClient();
        gcs = new GcsBillingStorage(http, base, "zoru-fe", new GcpMetadata(http, base, null, Clock.systemUTC()));
    }

    @AfterEach
    void stopFake() {
        server.stop(0);
    }

    @Test
    @DisplayName("Cloud Storage: sube sin sobrescribir, verifica CRC32C, descarga y respeta la empresa")
    void gcs() {
        gcs.put(7, PATH, XML, "application/xml");
        assertThat(objects).containsKey(PATH);
        assertThat(gcs.get(7, PATH)).isEqualTo(XML);
        assertThatThrownBy(() -> gcs.put(7, PATH, XML, "application/xml")).hasMessageContaining("ya existe");
        assertThatThrownBy(() -> gcs.get(70, PATH)).hasMessageContaining("no pertenece");
        assertThatThrownBy(() -> gcs.get(7, "company/7/2026/12/55/no-existe.xml"))
                .satisfies(e -> assertThat(((BillingStorageException) e).isNotFound()).isTrue());
        corrupt = true;
        assertThatThrownBy(() -> gcs.get(7, PATH)).hasMessageContaining("CRC32C");
        assertThatThrownBy(() -> gcs.put(7, "company/7/2026/12/55/otro.xml", XML, "application/xml")).hasMessageContaining("CRC32C");
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }
}
