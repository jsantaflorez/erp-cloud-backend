package com.erp.erp_cloud.service.reports.financial;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * C6 paso 2: adds up the summarized and the live part of a report query.
 * Rows with the same first keyCount columns are one row; the columns listed in
 * sumColumns are added (BigDecimal, null = 0); every other column keeps the
 * first row's value. Order: first appearance (callers that need an order sort
 * afterwards, as they already did with the live rows alone).
 */
public final class ReportRows {

    private ReportRows() {
    }

    public static List<Object[]> merge(List<Object[]> summarized, List<Object[]> live,
                                       int keyCount, int... sumColumns) {
        if (summarized == null || summarized.isEmpty()) {
            return live;
        }
        if (live == null || live.isEmpty()) {
            return summarized;
        }
        Map<List<Object>, Object[]> byKey = new LinkedHashMap<>();
        for (List<Object[]> part : List.of(summarized, live)) {
            for (Object[] row : part) {
                List<Object> key = Arrays.asList(Arrays.copyOf(row, keyCount));
                Object[] acc = byKey.get(key);
                if (acc == null) {
                    byKey.put(key, row.clone());
                    continue;
                }
                for (int col : sumColumns) {
                    acc[col] = amount(acc[col]).add(amount(row[col]));
                }
            }
        }
        return new ArrayList<>(byKey.values());
    }

    private static BigDecimal amount(Object value) {
        return value == null ? BigDecimal.ZERO : (BigDecimal) value;
    }
}
