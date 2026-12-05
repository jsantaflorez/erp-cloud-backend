package com.erp.erp_cloud.posting;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

/**
 * C3: takes the requests that are due, safely for several relay runs at the
 * same time (several Cloud Run instances, or Scheduler firing while a slow
 * run is still going): SELECT ... FOR UPDATE SKIP LOCKED, and each taken row
 * gets a lease (next_attempt_at pushed forward) before the lock is released,
 * so no other run picks it while this one posts it. Must run inside a
 * transaction (the caller's TransactionTemplate).
 */
@Component
class PostingQueue {

    /** How long a taken request stays reserved for the run that took it. */
    static final Duration LEASE = Duration.ofMinutes(5);

    private final JdbcTemplate jdbc;

    PostingQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Long> claimDue(int max) {
        LocalDateTime now = LocalDateTime.now();
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM posting_requests WHERE status = 'PENDING' AND next_attempt_at <= ? "
                        + "ORDER BY next_attempt_at, id LIMIT ? FOR UPDATE SKIP LOCKED",
                Long.class, Timestamp.valueOf(now), max);
        if (ids.isEmpty()) {
            return Collections.emptyList();
        }
        String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
        Object[] args = new Object[ids.size() + 2];
        args[0] = Timestamp.valueOf(now.plus(LEASE));
        args[1] = Timestamp.valueOf(now);
        for (int i = 0; i < ids.size(); i++) {
            args[i + 2] = ids.get(i);
        }
        jdbc.update("UPDATE posting_requests SET next_attempt_at = ?, updated_at = ? WHERE id IN (" + marks + ")", args);
        return ids;
    }
}
