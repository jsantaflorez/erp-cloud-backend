package com.erp.erp_cloud.security.filter;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-instance sliding window (the store AuthRateLimitFilter used before B5).
 * Only correct with a single application instance; selected with
 * app.security.rate-limit.store=memory and used by the unit tests.
 */
public class InMemoryRateLimitStore implements RateLimitStore {

    private static final int CLEANUP_THRESHOLD = 10_000;

    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    @Override
    public boolean tryAcquire(String key, int limit, long nowMs) {
        if (hits.size() > CLEANUP_THRESHOLD) {
            cleanup(nowMs);
        }
        Deque<Long> window = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (window) {
            prune(window, nowMs);
            if (window.size() >= limit) {
                return false;
            }
            window.addLast(nowMs);
            return true;
        }
    }

    private void cleanup(long nowMs) {
        hits.entrySet().removeIf(entry -> {
            Deque<Long> window = entry.getValue();
            synchronized (window) {
                prune(window, nowMs);
                return window.isEmpty();
            }
        });
    }

    private static void prune(Deque<Long> window, long nowMs) {
        while (!window.isEmpty() && nowMs - window.peekFirst() >= WINDOW_MS) {
            window.pollFirst();
        }
    }
}
