package com.erp.erp_cloud.service.billing.secrets;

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
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FE paso 5.3 B: secret names, local store and the Secret Manager REST client against a local fake. */
class BillingSecretStoresTest {

    @Test
    @DisplayName("Nombres por empresa y validacion de pertenencia")
    void names() {
        assertThat(BillingSecretNames.certificate(7, 3)).isEqualTo("fe-7-cert-3");
        assertThat(BillingSecretNames.certificatePassword("fe-7-cert-3")).isEqualTo("fe-7-cert-3-pw");
        assertThat(BillingSecretNames.softwarePin(7)).isEqualTo("fe-7-pin");
        assertThat(BillingSecretNames.technicalKey(7, 12)).isEqualTo("fe-7-tk-12");
        BillingSecretNames.requireOwned(7, "fe-7-pin");
        assertThatThrownBy(() -> BillingSecretNames.requireOwned(7, "fe-70-pin")).hasMessageContaining("no pertenece");
        assertThatThrownBy(() -> BillingSecretNames.requireOwned(7, "fe-8-pin")).hasMessageContaining("no pertenece");
        assertThatThrownBy(() -> BillingSecretNames.requireValid("../fe-7-pin")).hasMessageContaining("invalido");
        assertThatThrownBy(() -> BillingSecretNames.requireValid("fe-7-PIN")).hasMessageContaining("invalido");
    }

    @Test
    @DisplayName("Carpeta local (solo desarrollo): guarda, lee, reemplaza y rechaza nombres raros")
    void localStore(@TempDir Path dir) {
        LocalDirectorySecretStore s = new LocalDirectorySecretStore(dir);
        s.write("fe-7-pin", "1234".getBytes(StandardCharsets.UTF_8));
        s.write("fe-7-pin", "5678".getBytes(StandardCharsets.UTF_8));
        assertThat(new String(s.read("fe-7-pin"), StandardCharsets.UTF_8)).isEqualTo("5678");
        assertThatThrownBy(() -> s.read("fe-7-tk-1"))
                .isInstanceOf(BillingSecretException.class)
                .satisfies(e -> assertThat(((BillingSecretException) e).isNotFound()).isTrue());
        assertThatThrownBy(() -> s.write("../../x", new byte[1])).isInstanceOf(BillingSecretException.class);
    }

    // ------------------------------------------------------------------ Secret Manager fake

    HttpServer server;
    final Map<String, List<String>> versions = new ConcurrentHashMap<>();
    final AtomicInteger tokenCalls = new AtomicInteger();
    final List<String> authHeaders = new ArrayList<>();
    volatile boolean corruptCrc;
    GcpSecretManagerStore store;

    @BeforeEach
    void startFake() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/computeMetadata/v1/", ex -> {
            if (!"Google".equals(ex.getRequestHeaders().getFirst("Metadata-Flavor"))) {
                reply(ex, 403, "");
            } else if (ex.getRequestURI().getPath().endsWith("/token")) {
                tokenCalls.incrementAndGet();
                reply(ex, 200, "{\"access_token\":\"tok-1\",\"expires_in\":3599,\"token_type\":\"Bearer\"}");
            } else {
                reply(ex, 200, "zoru-produccion");
            }
        });
        Pattern secretPath = Pattern.compile("/v1/projects/zoru-produccion/secrets/([^/:]+)(.*)");
        server.createContext("/v1/projects/", ex -> {
            synchronized (authHeaders) {
                authHeaders.add(ex.getRequestHeaders().getFirst("Authorization"));
            }
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (path.equals("/v1/projects/zoru-produccion/secrets") && "POST".equals(ex.getRequestMethod())) {
                String id = ex.getRequestURI().getQuery().replace("secretId=", "");
                if (versions.putIfAbsent(id, new ArrayList<>()) != null) {
                    reply(ex, 409, "{\"error\":{\"status\":\"ALREADY_EXISTS\"}}");
                } else {
                    reply(ex, 200, "{\"name\":\"projects/zoru-produccion/secrets/" + id + "\"}");
                }
                return;
            }
            Matcher m = secretPath.matcher(path);
            if (!m.matches() || !versions.containsKey(m.group(1))) {
                reply(ex, 404, "{\"error\":{\"status\":\"NOT_FOUND\"}}");
                return;
            }
            List<String> v = versions.get(m.group(1));
            if (m.group(2).equals(":addVersion")) {
                Matcher d = Pattern.compile("\"data\":\"([^\"]*)\",\"dataCrc32c\":\"(\\d+)\"").matcher(body);
                assertThat(d.find()).isTrue();
                assertThat(Long.parseLong(d.group(2))).isEqualTo(GcpSecretManagerStore.crc32c(Base64.getDecoder().decode(d.group(1))));
                v.add(d.group(1));
                reply(ex, 200, "{}");
            } else if (m.group(2).equals("/versions/latest:access") && !v.isEmpty()) {
                String data = v.get(v.size() - 1);
                long crc = GcpSecretManagerStore.crc32c(Base64.getDecoder().decode(data)) + (corruptCrc ? 1 : 0);
                reply(ex, 200, "{\"name\":\"x\",\"payload\":{\"data\":\"" + data + "\",\"dataCrc32c\":\"" + crc + "\"}}");
            } else {
                reply(ex, 404, "{}");
            }
        });
        server.start();
        URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        store = new GcpSecretManagerStore(HttpClient.newHttpClient(), base, base, null, Clock.systemUTC());
    }

    @AfterEach
    void stopFake() {
        server.stop(0);
    }

    @Test
    @DisplayName("Secret Manager: crea, agrega versiones, lee la ultima con CRC32C y reusa el token")
    void gcp_roundTrip() {
        byte[] p12 = {0, 1, 2, (byte) 0xFF, 10, 13};
        store.write("fe-7-cert-3", p12);
        store.write("fe-7-cert-3", new byte[]{9, 9});   // second version, secret already exists (409)
        assertThat(store.read("fe-7-cert-3")).containsExactly(9, 9);
        assertThat(versions.get("fe-7-cert-3")).hasSize(2);
        assertThat(tokenCalls.get()).isEqualTo(1);
        assertThat(authHeaders).allMatch("Bearer tok-1"::equals);
    }

    @Test
    @DisplayName("Secret Manager: secreto inexistente y contenido danado dan errores claros")
    void gcp_errors() {
        assertThatThrownBy(() -> store.read("fe-7-pin"))
                .isInstanceOf(BillingSecretException.class)
                .satisfies(e -> assertThat(((BillingSecretException) e).isNotFound()).isTrue());
        store.write("fe-7-pin", "1234".getBytes(StandardCharsets.UTF_8));
        corruptCrc = true;
        assertThatThrownBy(() -> store.read("fe-7-pin")).hasMessageContaining("CRC32C").hasMessageNotContaining("1234");
        assertThatThrownBy(() -> store.read("fe-7-../x")).hasMessageContaining("invalido");
    }

    private static void reply(HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
        if (b.length > 0) ex.getResponseBody().write(b);
        ex.close();
    }
}
