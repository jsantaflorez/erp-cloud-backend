package com.erp.erp_cloud.security.filter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B5 (2026-12-02): the auth rate limit counters in MySQL (V13). Two store
 * objects stand for two Cloud Run instances: they must share one limit.
 */
@Tag("integration")
@SpringBootTest
class JdbcRateLimitStoreIntegrationTest {

    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    private final List<String> keys = new ArrayList<>();

    private String key() {
        String k = "/api/auth/login|test-" + UUID.randomUUID();
        keys.add(k);
        return k;
    }

    @AfterEach
    void cleanUp() {
        for (String k : keys) {
            jdbc.update("DELETE FROM auth_rate_limit WHERE rl_key = ?", JdbcRateLimitStore.hash(k));
        }
    }

    @Test
    @DisplayName("Dos instancias comparten el mismo límite")
    void twoInstancesShareTheLimit() {
        JdbcRateLimitStore instanceA = new JdbcRateLimitStore(jdbc, transactionManager);
        JdbcRateLimitStore instanceB = new JdbcRateLimitStore(jdbc, transactionManager);
        String k = key();
        long t0 = 1_000L * RateLimitStore.WINDOW_MS; // start of a minute
        assertThat(instanceA.tryAcquire(k, 3, t0)).isTrue();
        assertThat(instanceB.tryAcquire(k, 3, t0 + 1)).isTrue();
        assertThat(instanceA.tryAcquire(k, 3, t0 + 2)).isTrue();
        assertThat(instanceB.tryAcquire(k, 3, t0 + 3)).isFalse();
        // other keys (other IPs) are independent
        assertThat(instanceB.tryAcquire(key(), 3, t0 + 3)).isTrue();
    }

    @Test
    @DisplayName("El minuto anterior pesa en proporción; pasados 2 minutos el contador se libera")
    void slidingWindow() {
        JdbcRateLimitStore store = new JdbcRateLimitStore(jdbc, transactionManager);
        String k = key();
        long t0 = 2_000L * RateLimitStore.WINDOW_MS;
        for (int i = 0; i < 4; i++) {
            assertThat(store.tryAcquire(k, 4, t0 + i)).isTrue();
        }
        // 15 s into the next minute: 4 x 0.75 = 3 from the previous one, +1 now = 4 -> allowed
        assertThat(store.tryAcquire(k, 4, t0 + RateLimitStore.WINDOW_MS + 15_000)).isTrue();
        // and one more at the same moment: 3 + 2 = 5 -> rejected
        assertThat(store.tryAcquire(k, 4, t0 + RateLimitStore.WINDOW_MS + 15_001)).isFalse();
        // two minutes later nothing of that remains
        assertThat(store.tryAcquire(k, 4, t0 + 3 * RateLimitStore.WINDOW_MS)).isTrue();
    }

    @Test
    @DisplayName("Con peticiones simultáneas no se pierde ningún conteo")
    void concurrentHitsAreNotLost() throws Exception {
        String k = key();
        long t0 = 3_000L * RateLimitStore.WINDOW_MS;
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                JdbcRateLimitStore store = new JdbcRateLimitStore(jdbc, transactionManager);
                calls.add(() -> store.tryAcquire(k, 5, t0));
            }
            long allowed = 0;
            for (Future<Boolean> f : pool.invokeAll(calls)) {
                if (f.get()) allowed++;
            }
            assertThat(allowed).isEqualTo(5);
            Long hits = jdbc.queryForObject("SELECT hits FROM auth_rate_limit WHERE rl_key = ? AND window_start = ?",
                    Long.class, JdbcRateLimitStore.hash(k), t0 / RateLimitStore.WINDOW_MS);
            assertThat(hits).isEqualTo(20L);
        } finally {
            pool.shutdownNow();
        }
    }
}
