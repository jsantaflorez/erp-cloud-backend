package com.erp.erp_cloud.service.billing;

import com.erp.erp_cloud.enums.SalesDocumentKind;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Concepto de correccion of the credit and debit notes (Anexo 1.9, tables 13.2.7.4 and 13.2.7.5; cbc:ResponseCode of
 * cac:DiscrepancyResponse). The description goes in cbc:Description and must be the text of the list, accents
 * included: the DIAN notifies CBF04 otherwise (2026-12-31, NC1 de SIEWIN).
 */
public final class CorrectionConcepts {

    public static final String NC_ANNULMENT = "2";

    private static final Map<String, String> CREDIT = new LinkedHashMap<>();
    private static final Map<String, String> DEBIT = new LinkedHashMap<>();

    static {
        CREDIT.put("1", "Devoluci\u00f3n parcial de los bienes y/o no aceptaci\u00f3n parcial del servicio");
        CREDIT.put(NC_ANNULMENT, "Anulaci\u00f3n de factura electr\u00f3nica");
        CREDIT.put("3", "Rebaja o descuento parcial o total");
        CREDIT.put("4", "Ajuste de precio");
        CREDIT.put("5", "Descuento comercial por pronto pago");
        CREDIT.put("6", "Descuento comercial por volumen de ventas");
        DEBIT.put("1", "Intereses");
        DEBIT.put("2", "Gastos por cobrar");
        DEBIT.put("3", "Cambio del valor");
        DEBIT.put("4", "Otros");
    }

    private CorrectionConcepts() {
    }

    public static Map<String, String> of(SalesDocumentKind kind) {
        return switch (kind) {
            case NC -> CREDIT;
            case ND -> DEBIT;
            default -> Map.of();
        };
    }

    public static boolean isValid(SalesDocumentKind kind, String code) {
        return code != null && of(kind).containsKey(code.trim());
    }

    public static String label(SalesDocumentKind kind, String code) {
        return code == null ? null : of(kind).get(code.trim());
    }
}
