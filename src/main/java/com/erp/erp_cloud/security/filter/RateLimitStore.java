package com.erp.erp_cloud.security.filter;

/**
 * Where the auth rate limit keeps its counters (B5, 2026-12-02).
 *
 * The default is {@link JdbcRateLimitStore}: a MySQL table shared by every
 * application instance, so Cloud Run can run more than one instance without
 * multiplying the limit. {@link InMemoryRateLimitStore} keeps the old
 * per-instance map (unit tests, or app.security.rate-limit.store=memory).
 */
public interface RateLimitStore {

    /** Window length shared by every implementation: one minute. */
    long WINDOW_MS = 60_000L;

    /**
     * Records one hit for {@code key} at {@code nowMs} and answers whether it
     * is still within {@code limit} hits per window.
     */
    boolean tryAcquire(String key, int limit, long nowMs);
}
