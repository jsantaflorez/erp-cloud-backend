package com.erp.erp_cloud.audit;

import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Bitacora general (2026-12-04): turns business snapshots into the clean
 * JSON stored in audit_logs.changes_json (rule 2 of the user's design):
 *  - creation: {"after": {...business fields...}}
 *  - annulment/deletion: {"before": {...}}
 *  - edition: {"changes": {"field": {"before": x, "after": y}, ...}} with
 *    ONLY the fields that changed.
 * Technical fields (ids, versions, timestamps, auditing columns, hashes,
 * tokens, passwords) are always dropped.
 */
public final class AuditDiff {

    /** Exact keys never stored. */
    private static final Set<String> TECHNICAL_KEYS = Set.of(
            "id", "version", "createdAt", "updatedAt", "createdBy", "updatedBy",
            "historyCount", "correlationId", "timestamp", "logoDataUrl");

    private AuditDiff() {
    }

    /** Null when there is nothing worth storing (e.g. an edit that changed no business field). */
    public static Map<String, Object> build(ObjectMapper mapper, Object before, Object after) {
        Map<String, Object> b = clean(mapper, before);
        Map<String, Object> a = clean(mapper, after);
        Map<String, Object> out = new LinkedHashMap<>();
        if (b == null && a == null) {
            return null;
        }
        if (b == null) {
            out.put("after", a);
            return out;
        }
        if (a == null) {
            out.put("before", b);
            return out;
        }
        Map<String, Object> changes = new LinkedHashMap<>();
        for (String key : union(b, a)) {
            Object vb = b.get(key);
            Object va = a.get(key);
            if (!Objects.equals(vb, va)) {
                Map<String, Object> pair = new LinkedHashMap<>();
                pair.put("before", vb);
                pair.put("after", va);
                changes.put(key, pair);
            }
        }
        if (changes.isEmpty()) {
            return null;
        }
        out.put("changes", changes);
        return out;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> clean(ObjectMapper mapper, Object snapshot) {
        if (snapshot == null) {
            return null;
        }
        Object tree = snapshot instanceof Map<?, ?> ? snapshot : mapper.convertValue(snapshot, Map.class);
        return (Map<String, Object>) cleanValue(tree);
    }

    private static Object cleanValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                if (isTechnical(key) || e.getValue() == null) {
                    continue;
                }
                out.put(key, cleanValue(e.getValue()));
            }
            return out;
        }
        if (value instanceof Iterable<?> list) {
            java.util.List<Object> out = new java.util.ArrayList<>();
            for (Object item : list) {
                out.add(cleanValue(item));
            }
            return out;
        }
        return value;
    }

    static boolean isTechnical(String key) {
        if (TECHNICAL_KEYS.contains(key)) {
            return true;
        }
        String k = key.toLowerCase(Locale.ROOT);
        return k.contains("password") || k.contains("token") || k.endsWith("hash") || k.contains("secret");
    }

    private static Set<String> union(Map<String, Object> a, Map<String, Object> b) {
        Set<String> keys = new java.util.LinkedHashSet<>(a.keySet());
        keys.addAll(b.keySet());
        return keys;
    }
}
