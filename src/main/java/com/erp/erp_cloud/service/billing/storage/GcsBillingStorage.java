package com.erp.erp_cloud.service.billing.storage;

import com.erp.erp_cloud.service.billing.gcp.GcpMetadata;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.zip.CRC32C;

/**
 * FE (design 5.2): Cloud Storage through its JSON API with the service-account token (no client library). Private
 * bucket, no public URLs. Uploads use ifGenerationMatch=0, so an existing object is never overwritten, and the CRC32C
 * that Google reports is checked against the bytes sent; downloads are checked the same way.
 *
 * Permission needed by the backend service account on the bucket only: roles/storage.objectCreator +
 * roles/storage.objectViewer (no delete: files are evidence and the bucket has retention).
 */
public class GcsBillingStorage implements BillingStorage {

    public static final URI API = URI.create("https://storage.googleapis.com");

    private final HttpClient http;
    private final URI api;
    private final String bucket;
    private final GcpMetadata gcp;
    private final ObjectMapper json = new ObjectMapper();

    public GcsBillingStorage(HttpClient http, URI api, String bucket, GcpMetadata gcp) {
        if (bucket == null || bucket.isBlank()) throw new IllegalArgumentException("Falta el bucket de facturacion.");
        this.http = http;
        this.api = api;
        this.bucket = bucket.trim();
        this.gcp = gcp;
    }

    @Override
    public void put(long companyId, String path, byte[] content, String contentType) {
        BillingStoragePaths.requireOwned(companyId, path);
        URI uri = URI.create(api + "/upload/storage/v1/b/" + bucket + "/o?uploadType=media&ifGenerationMatch=0&name=" + enc(path));
        HttpResponse<String> r = send(HttpRequest.newBuilder(uri)
                .header("Content-Type", contentType == null ? "application/octet-stream" : contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(content)), path, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() == 412) throw new BillingStorageException("El archivo ya existe: " + path + ".", false, null);
        if (r.statusCode() / 100 != 2) {
            throw new BillingStorageException("No se pudo guardar " + path + " (HTTP " + r.statusCode() + ").", false, null);
        }
        Object crc = json.readValue(r.body(), Map.class).get("crc32c");
        if (crc != null && !crc.toString().equals(crc32cBase64(content))) {
            throw new BillingStorageException("El archivo " + path + " llego danado a Cloud Storage (CRC32C).", false, null);
        }
    }

    @Override
    public byte[] get(long companyId, String path) {
        BillingStoragePaths.requireOwned(companyId, path);
        URI uri = URI.create(api + "/storage/v1/b/" + bucket + "/o/" + enc(path) + "?alt=media");
        HttpResponse<byte[]> r = send(HttpRequest.newBuilder(uri).GET(), path, HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() == 404) throw new BillingStorageException("No existe el archivo " + path + ".", true, null);
        if (r.statusCode() != 200) {
            throw new BillingStorageException("No se pudo leer " + path + " (HTTP " + r.statusCode() + ").", false, null);
        }
        String hash = r.headers().allValues("x-goog-hash").stream()
                .flatMap(v -> java.util.Arrays.stream(v.split(",")))
                .map(String::trim).filter(v -> v.startsWith("crc32c=")).map(v -> v.substring(7)).findFirst().orElse(null);
        if (hash != null && !hash.equals(crc32cBase64(r.body()))) {
            throw new BillingStorageException("El archivo " + path + " llego danado (CRC32C).", false, null);
        }
        return r.body();
    }

    private <T> HttpResponse<T> send(HttpRequest.Builder b, String path, HttpResponse.BodyHandler<T> handler) {
        try {
            return http.send(b.header("Authorization", "Bearer " + gcp.token()).timeout(Duration.ofSeconds(30)).build(), handler);
        } catch (GcpMetadata.GcpException e) {
            throw new BillingStorageException(e.getMessage(), false, e);
        } catch (IOException e) {
            throw new BillingStorageException("Cloud Storage no respondio para " + path + ".", false, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BillingStorageException("Operacion con " + path + " interrumpida.", false, e);
        }
    }

    private static String enc(String path) {
        return URLEncoder.encode(path, StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** Google reports CRC32C as base64 of the 4 big-endian bytes. */
    static String crc32cBase64(byte[] data) {
        CRC32C c = new CRC32C();
        c.update(data);
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(4).putInt((int) c.getValue()).array());
    }
}
