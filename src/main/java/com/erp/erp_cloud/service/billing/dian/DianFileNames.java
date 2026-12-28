package com.erp.erp_cloud.service.billing.dian;

import com.erp.erp_cloud.enums.SalesDocumentKind;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * FE paso 5.3: file names (Anexo 1.9, 6.5.7 and 6.5.8) and the ZIP that travels to the DIAN web service.
 *
 * Pattern: prefix + NIT without DV (10 digits) + "000" (software propio) + year (2 digits) + consecutive of files
 * sent (8 hexadecimal digits, restarts at 1 every January 1st). The consecutive is kept by the caller per company
 * and year. Note: the annex text says hexadecimal while its own example shows "00000011" for the 11th invoice;
 * the DIAN does not validate it, ZORU follows the text.
 */
public final class DianFileNames {

    /** Code "ppp" of the annex for software propio. */
    static final String SOFTWARE_PROPIO = "000";

    private DianFileNames() {}

    public static String xmlName(SalesDocumentKind kind, String nit, int year, long consecutive) {
        return prefix(kind) + base(nit, year, consecutive) + ".xml";
    }

    public static String zipName(String nit, int year, long consecutive) {
        return "z" + base(nit, year, consecutive) + ".zip";
    }

    /** ZIP with a single XML (the synchronous service accepts exactly one document). */
    public static byte[] zip(String xmlName, byte[] xml) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(xml.length / 3 + 512);
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(xmlName));
            z.write(xml);
            z.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static String base(String nit, int year, long consecutive) {
        String digits = nit == null ? "" : nit.replaceAll("\\D", "");
        if (digits.isEmpty() || digits.length() > 10) throw new IllegalArgumentException("NIT invalido para el nombre del archivo.");
        if (consecutive < 1 || consecutive > 0xFFFFFFFFL) throw new IllegalArgumentException("Consecutivo de archivo fuera de rango.");
        return "0".repeat(10 - digits.length()) + digits + SOFTWARE_PROPIO
                + String.format("%02d", Math.floorMod(year, 100)) + String.format("%08X", consecutive);
    }

    private static String prefix(SalesDocumentKind kind) {
        return switch (kind) {
            case FV -> "fv";
            case NC -> "nc";
            case ND -> "nd";
            case DS -> "ds";
        };
    }
}
