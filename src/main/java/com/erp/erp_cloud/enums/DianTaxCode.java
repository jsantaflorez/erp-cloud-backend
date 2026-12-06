package com.erp.erp_cloud.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * C5 (2026-12-05): DIAN tax codes ("tributos") of the electronic-invoice
 * technical annex (Anexo Tecnico de Factura Electronica). Every tax of the
 * catalog must carry one (V21 filled them from the type). Keep in step with
 * the annex when the DIAN adds a tax.
 */
public enum DianTaxCode {
    IVA("01", "IVA"),
    IC("02", "Impuesto al consumo departamental"),
    ICA("03", "Industria y comercio (ICA)"),
    INC("04", "Impuesto nacional al consumo (INC)"),
    RETE_IVA("05", "Retención de IVA"),
    RETE_RENTA("06", "Retención en la fuente (renta)"),
    RETE_ICA("07", "Retención de ICA"),
    IC_PORCENTUAL("08", "Impuesto al consumo porcentual"),
    INC_BOLSAS("22", "Impuesto a las bolsas plásticas"),
    IN_CARBONO("23", "Impuesto al carbono"),
    IN_COMBUSTIBLES("24", "Impuesto a los combustibles"),
    IBUA("34", "Bebidas ultraprocesadas azucaradas (IBUA)"),
    ICUI("35", "Comestibles ultraprocesados (ICUI)"),
    OTROS("ZZ", "Otros tributos");

    private final String code;
    private final String label;

    DianTaxCode(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    public static Optional<DianTaxCode> ofCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String c = code.trim().toUpperCase();
        return Arrays.stream(values()).filter(v -> v.code.equals(c)).findFirst();
    }

    /** Suggestion from the free-text type (same rules as V21). Empty when it can't be told. */
    public static Optional<DianTaxCode> suggestFor(String type, TaxCategory category) {
        String t = type == null ? "" : type.trim().toUpperCase();
        if (t.startsWith("RETEFUENTE") || t.startsWith("RETERENTA")) return Optional.of(RETE_RENTA);
        if (t.startsWith("RETEICA")) return Optional.of(RETE_ICA);
        if (t.startsWith("RETEIVA")) return Optional.of(RETE_IVA);
        if (t.startsWith("IMPOCONSUMO") || t.startsWith("INC")) return Optional.of(INC);
        if (t.startsWith("IVA") || category == TaxCategory.IVA) return Optional.of(IVA);
        if (t.equals("ICA")) return Optional.of(ICA);
        if (t.startsWith("IMP_SALUDABLE")) return Optional.empty();
        if (t.startsWith("IMP_CARBONO")) return Optional.of(IN_CARBONO);
        return Optional.empty();
    }
}
