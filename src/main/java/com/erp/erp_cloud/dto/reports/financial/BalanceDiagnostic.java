package com.erp.erp_cloud.dto.reports.financial;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/**
 * One possible cause of an out-of-balance Balance General, found by the
 * report itself (2026-12-06, asked by the user: "ayudar al usuario a
 * descifrar la posible causa").
 *
 * kind: UNBALANCED_ENTRIES (journal entries whose debits and credits differ),
 * UNCLASSIFIED_ACCOUNTS (accounts with a balance that enter neither the
 * Balance nor the year's result) or UNEXPLAINED (nothing found).
 * amount: what this cause adds up to (debit-positive), null for UNEXPLAINED.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class BalanceDiagnostic {

    private String kind;
    private BigDecimal amount;
    private List<Item> items;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private String label;
        private String detail;
        private BigDecimal amount;
    }
}
