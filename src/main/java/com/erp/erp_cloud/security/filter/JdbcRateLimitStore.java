package com.erp.erp_cloud.security.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Auth rate limit counters in MySQL (B5, 2026-12-02; audit F1-26), table
 * auth_rate_limit (migration V13). Shared by every application instance, so
 * the limit no longer depends on Cloud Run staying at one instance.
 *
 * Algorithm: sliding-window counter. One row per key and minute; the
 * estimate is hits(previous minute) x (share of it still inside the last 60 s)
 * + hits(current minute). Every attempt is counted, also the rejected ones,
 * so a client that keeps hammering stays blocked instead of getting a fresh
 * slot every few seconds.
 *
 * The upsert row-locks (key, minute), so concurrent requests from several
 * instances are serialized on that row and the count cannot be lost.
 * The key is stored as SHA-256 (path|ip): the table never holds a raw IP.
 *
 * If the database fails the request is let through (fail-open) and logged:
 * without the database the login itself cannot succeed anyway, and failing
 * closed would turn a database hiccup into a total lockout.
 */
@Slf4j
public class JdbcRateLimitStore implements RateLimitStore {

    /** Roughly one call in this many also deletes windows older than two minutes. */
    private static final int CLEANUP_ONE_IN = 200;
    private static final int MAX_ATTEMPTS = 3;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public JdbcRateLimitStore(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // READ COMMITTED: no gap locks, so first inserts of the same new key
        // from several instances queue on the row instead of deadlocking.
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public boolean tryAcquire(String key, int limit, long nowMs) {
        String hashed = hash(key);
        long window = nowMs / WINDOW_MS;
        double elapsed = (nowMs % WINDOW_MS) / (double) WINDOW_MS;
        try {
            Boolean allowed = countWithRetry(hashed, window, elapsed, limit);
            if (ThreadLocalRandom.current().nextInt(CLEANUP_ONE_IN) == 0) {
                jdbc.update("DELETE FROM auth_rate_limit WHERE window_start < ?", window - 2);
            }
            return Boolean.TRUE.equals(allowed);
        } catch (DataAccessException e) {
            log.error("AUTH_RATE_LIMIT_STORE_ERROR | failing open | {}", e.getMessage());
            return true;
        }
    }

    /** A lock timeout or deadlock between instances is retried, not treated as a store failure. */
    private Boolean countWithRetry(String hashed, long window, double elapsed, int limit) {
        for (int attempt = 1; ; attempt++) {
            try {
                return count(hashed, window, elapsed, limit);
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= MAX_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private Boolean count(String hashed, long window, double elapsed, int limit) {
        return tx.execute(status -> {
            jdbc.update("INSERT INTO auth_rate_limit (rl_key, window_start, hits) VALUES (?, ?, 1) "
                    + "ON DUPLICATE KEY UPDATE hits = hits + 1", hashed, window);
            long[] counts = new long[2]; // [0] previous minute, [1] current minute
            jdbc.query("SELECT window_start, hits FROM auth_rate_limit "
                            + "WHERE rl_key = ? AND window_start IN (?, ?)",
                    rs -> {
                        int slot = rs.getLong("window_start") == window ? 1 : 0;
                        counts[slot] = rs.getLong("hits");
                    },
                    hashed, window - 1, window);
            double estimate = counts[0] * (1.0 - elapsed) + counts[1];
            return estimate <= limit;
        });
    }

    /** SHA-256 hex of the raw key (path|ip); also used by the tests to clean up. */
    static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
