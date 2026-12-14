package com.erp.erp_cloud.dto;

import java.util.List;

/**
 * Activacion por paquetes, Fase 1 (2026-12-12): result (or preview) of
 * activating / deactivating a whole branch of the chart of accounts.
 * changed = accounts whose state changes (or would change); skipped =
 * accounts left active on purpose, with the reason code
 * (HAS_MOVEMENTS, TAX, DOCUMENT_TYPE, CLOSING_ACCOUNT).
 */
public record ChartBranchChangeDTO(String rootCode, String rootName, boolean activate,
                                   int changed, List<Skipped> skipped) {

    public record Skipped(String code, String name, String reason) {}
}
