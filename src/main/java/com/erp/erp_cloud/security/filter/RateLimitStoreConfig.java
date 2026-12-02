package com.erp.erp_cloud.security.filter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Picks the auth rate limit store (B5, 2026-12-02):
 * app.security.rate-limit.store=jdbc (default, shared MySQL table) or memory
 * (per instance; only valid with a single instance).
 */
@Configuration
public class RateLimitStoreConfig {

    @Bean
    public RateLimitStore rateLimitStore(
            @Value("${app.security.rate-limit.store:jdbc}") String store,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager) {
        if ("memory".equalsIgnoreCase(store)) {
            return new InMemoryRateLimitStore();
        }
        return new JdbcRateLimitStore(jdbcTemplate, transactionManager);
    }
}
