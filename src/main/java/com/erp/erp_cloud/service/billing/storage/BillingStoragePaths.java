package com.erp.erp_cloud.service.billing.storage;

import java.util.regex.Pattern;

/**
 * FE (V31, design 5.2): Cloud Storage paths of electronic-invoicing files. Every path starts with
 * "company/&lt;companyId&gt;/" (also enforced by CHECK constraints in the database) and {@link #requireOwned} is called
 * with the company of the token before any read or write, so a path of another company is never touched.
 *
 * company/&lt;companyId&gt;/&lt;yyyy&gt;/&lt;MM&gt;/&lt;documentId&gt;/&lt;fileName&gt;
 */
public final class BillingStoragePaths {

    private static final Pattern FILE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,120}");
    private static final Pattern PATH = Pattern.compile("company/[0-9]+/[0-9]{4}/[0-9]{2}/[0-9]+/[A-Za-z0-9][A-Za-z0-9._-]{0,120}");

    private BillingStoragePaths() {}

    public static String document(long companyId, int year, int month, long documentId, String fileName) {
        if (fileName == null || !FILE.matcher(fileName).matches() || fileName.contains("..")) {
            throw new IllegalArgumentException("Nombre de archivo invalido.");
        }
        if (month < 1 || month > 12) throw new IllegalArgumentException("Mes invalido.");
        return "company/" + companyId + "/" + String.format("%04d/%02d", year, month) + "/" + documentId + "/" + fileName;
    }

    public static void requireOwned(long companyId, String path) {
        if (path == null || !PATH.matcher(path).matches() || path.contains("..")) {
            throw new IllegalArgumentException("Ruta de archivo invalida.");
        }
        if (!path.startsWith("company/" + companyId + "/")) {
            throw new IllegalArgumentException("El archivo no pertenece a la empresa actual.");
        }
    }
}
