package com.erp.erp_cloud.service.billing.dian;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * FE: municipalities and departments with the names the DIAN expects in the XML (Anexo 1.9 tables 13.4.2 and 13.4.3,
 * Caja de herramientas v2026-2). ZORU's cities table keeps its own display names (e.g. "ARMENIA-QUINDIO"); the XML
 * always uses these. Loaded once from resources/billing/dian-municipios.csv.
 */
public final class DianLocations {

    public record Municipality(String code, String departmentCode, String departmentName, String name) {}

    /** Table 13.4.2 (CountrySubentity names). */
    private static final Map<String, String> DEPARTMENTS = Map.ofEntries(
            Map.entry("91", "Amazonas"), Map.entry("05", "Antioquia"), Map.entry("81", "Arauca"),
            Map.entry("08", "Atl\u00e1ntico"), Map.entry("11", "Bogot\u00e1"), Map.entry("13", "Bol\u00edvar"),
            Map.entry("15", "Boyac\u00e1"), Map.entry("17", "Caldas"), Map.entry("18", "Caquet\u00e1"),
            Map.entry("85", "Casanare"), Map.entry("19", "Cauca"), Map.entry("20", "Cesar"),
            Map.entry("27", "Choc\u00f3"), Map.entry("23", "C\u00f3rdoba"), Map.entry("25", "Cundinamarca"),
            Map.entry("94", "Guain\u00eda"), Map.entry("95", "Guaviare"), Map.entry("41", "Huila"),
            Map.entry("44", "La Guajira"), Map.entry("47", "Magdalena"), Map.entry("50", "Meta"),
            Map.entry("52", "Nari\u00f1o"), Map.entry("54", "Norte de Santander"), Map.entry("86", "Putumayo"),
            Map.entry("63", "Quind\u00edo"), Map.entry("66", "Risaralda"), Map.entry("88", "San Andr\u00e9s y Providencia"),
            Map.entry("68", "Santander"), Map.entry("70", "Sucre"), Map.entry("73", "Tolima"),
            Map.entry("76", "Valle del Cauca"), Map.entry("97", "Vaup\u00e9s"), Map.entry("99", "Vichada"));

    private static final Map<String, Municipality> MUNICIPALITIES = load();

    private DianLocations() {}

    /** @param daneCode 5-digit DANE code ("63001"); 4 digits are left-padded. */
    public static Optional<Municipality> municipality(String daneCode) {
        if (daneCode == null) return Optional.empty();
        String c = daneCode.trim();
        if (c.matches("\\d{4}")) c = "0" + c;
        Municipality m = MUNICIPALITIES.get(c);
        return m == null ? Optional.empty()
                : Optional.of(new Municipality(m.code(), m.departmentCode(), DEPARTMENTS.getOrDefault(m.departmentCode(), m.departmentName()), m.name()));
    }

    /** Number of municipalities loaded (checked by tests). */
    public static int size() {
        return MUNICIPALITIES.size();
    }

    private static Map<String, Municipality> load() {
        Map<String, Municipality> m = new HashMap<>(1400);
        try (InputStream in = DianLocations.class.getResourceAsStream("/billing/dian-municipios.csv")) {
            if (in == null) throw new IllegalStateException("Falta billing/dian-municipios.csv");
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split(";", -1);
                m.put(p[0], new Municipality(p[0], p[1], p[2], p[3]));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return Map.copyOf(m);
    }
}
