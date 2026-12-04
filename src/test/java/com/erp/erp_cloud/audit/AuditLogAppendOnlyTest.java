package com.erp.erp_cloud.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bitacora general (2026-12-04), rule 3 of the user's design: audit_logs is
 * append-only. Fails the build if any main source or migration ever
 * updates, deletes, truncates or drops it.
 */
class AuditLogAppendOnlyTest {

    private static final Pattern FORBIDDEN = Pattern.compile(
            "(?is)(update\\s+`?audit_logs`?\\b|delete\\s+from\\s+`?audit_logs`?\\b"
                    + "|truncate\\s+(table\\s+)?`?audit_logs`?\\b|drop\\s+table\\s+(if\\s+exists\\s+)?`?audit_logs`?\\b"
                    + "|alter\\s+table\\s+`?audit_logs`?\\s+drop\\b)");

    @Test
    @DisplayName("Nada en el código ni en las migraciones edita, borra o vacía audit_logs")
    void auditLogsIsAppendOnly() throws IOException {
        List<String> offenders = new ArrayList<>();
        for (String root : List.of("src/main/java", "src/main/resources")) {
            try (Stream<Path> files = Files.walk(Path.of(root))) {
                for (Path file : files.filter(Files::isRegularFile)
                        .filter(f -> f.toString().endsWith(".java") || f.toString().endsWith(".sql"))
                        .toList()) {
                    String text = Files.readString(file, StandardCharsets.UTF_8);
                    if (FORBIDDEN.matcher(text).find()) {
                        offenders.add(file.toString());
                    }
                }
            }
        }
        assertThat(offenders).as("archivos que modifican o borran audit_logs").isEmpty();
    }
}
