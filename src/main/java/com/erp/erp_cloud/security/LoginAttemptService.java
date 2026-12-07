package com.erp.erp_cloud.security;

import com.erp.erp_cloud.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.LockedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Lockout after failed passwords -- B5 (2026-12-02, audit F1-26), replaces
 * the account-wide lock of A2 (2026-11-02).
 *
 * Before: 5 wrong passwords locked the ACCOUNT for 15 minutes from anywhere,
 * and the failures never expired. Anyone who knew an accountant's e-mail
 * could keep that account locked forever with 5 attempts every 15 minutes.
 *
 * Now (decision of the user, 2026-12-02), failures are counted in MySQL
 * (table auth_login_failures, V14), per minute, under two keys:
 *  - e-mail + IP: max-failed-attempts (5) in the last lock-minutes (15)
 *    block that e-mail FROM THAT IP only. The real user, from another IP,
 *    still gets in.
 *  - e-mail alone: account-max-failures (30) in the last
 *    account-window-minutes (60) block it from every IP, against an attack
 *    spread over many IPs.
 * Failures older than the window simply stop counting.
 *
 * Unknown e-mails are counted the same way, so the lock reveals nothing
 * about which e-mails exist. Keys are stored as SHA-256; the table holds no
 * e-mail or IP in clear. users.locked_until is no longer written here; it is
 * still honored (UserPrincipal) if someone sets it by hand.
 *
 * Writes run in their own transaction: the login itself runs read-only and
 * a failed password rolls it back, which would otherwise lose the count.
 */
@Slf4j
@Service
public class LoginAttemptService {

    private static final long MINUTE_MS = 60_000L;
    /** Roughly one failure in this many also deletes rows older than the longest window. */
    private static final int CLEANUP_ONE_IN = 100;

    private final UserRepository userRepository;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ClientIpResolver clientIpResolver;
    private final int maxFailedAttempts;
    private final long lockMinutes;
    private final int accountMaxFailures;
    private final long accountWindowMinutes;

    public LoginAttemptService(
            UserRepository userRepository,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            ClientIpResolver clientIpResolver,
            @Value("${app.security.login.max-failed-attempts:5}") int maxFailedAttempts,
            @Value("${app.security.login.lock-minutes:15}") long lockMinutes,
            @Value("${app.security.login.account-max-failures:30}") int accountMaxFailures,
            @Value("${app.security.login.account-window-minutes:60}") long accountWindowMinutes) {
        this.userRepository = userRepository;
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactionManager);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.clientIpResolver = clientIpResolver;
        this.maxFailedAttempts = maxFailedAttempts;
        this.lockMinutes = lockMinutes;
        this.accountMaxFailures = accountMaxFailures;
        this.accountWindowMinutes = accountWindowMinutes;
    }

    /** Throws LockedException (-> ACCOUNT_LOCKED) when this e-mail may not try a password now. */
    public void assertNotBlocked(String email) {
        assertNotBlocked(email, clientIpResolver.currentRequestIp(), System.currentTimeMillis());
    }

    void assertNotBlocked(String email, String ip, long nowMs) {
        long minute = nowMs / MINUTE_MS;
        long fromIp = failures(ipKey(email, ip), minute - lockMinutes + 1);
        long fromAll = failures(accountKey(email), minute - accountWindowMinutes + 1);
        if (fromIp >= maxFailedAttempts || fromAll >= accountMaxFailures) {
            log.warn("AUTH_LOCKOUT | identityHash: {} | fromThisIp: {} | fromAllIps: {}",
                    email.hashCode(), fromIp, fromAll);
            throw new LockedException("Too many failed attempts.");
        }
    }

    /** Counts a failed password for this e-mail from the current request's IP. */
    public void recordFailure(String email) {
        recordFailure(email, clientIpResolver.currentRequestIp(), System.currentTimeMillis());
    }

    void recordFailure(String email, String ip, long nowMs) {
        long minute = nowMs / MINUTE_MS;
        tx.executeWithoutResult(status -> {
            String sql = "INSERT INTO auth_login_failures (fail_key, window_start, failures) VALUES (?, ?, 1) "
                    + "ON DUPLICATE KEY UPDATE failures = failures + 1";
            jdbc.update(sql, ipKey(email, ip), minute);
            jdbc.update(sql, accountKey(email), minute);
            // FIX (2026-12-07): the occasional cleanup ran OUTSIDE this
            // transaction, i.e. inside the caller's -- and the login step 1
            // is @Transactional(readOnly = true), so roughly one wrong
            // password in CLEANUP_ONE_IN answered 500 ("Connection is
            // read-only") instead of 401. Found by an integration test that
            // failed at random.
            if (ThreadLocalRandom.current().nextInt(CLEANUP_ONE_IN) == 0) {
                long oldest = minute - Math.max(lockMinutes, accountWindowMinutes);
                jdbc.update("DELETE FROM auth_login_failures WHERE window_start < ?", oldest);
            }
        });
    }

    /** After a right password: forgets this IP's failures for the user and records the login. */
    public void recordSuccess(Long userId) {
        String ip = clientIpResolver.currentRequestIp();
        tx.executeWithoutResult(status -> userRepository.findById(userId).ifPresent(user -> {
            jdbc.update("DELETE FROM auth_login_failures WHERE fail_key = ?", ipKey(user.getEmail(), ip));
            user.setFailedLoginAttempts(0);
            user.setLockedUntil(null);
            user.setLastLoginAt(LocalDateTime.now());
            userRepository.save(user);
        }));
    }

    private long failures(String key, long fromMinute) {
        Long sum = jdbc.queryForObject(
                "SELECT COALESCE(SUM(failures), 0) FROM auth_login_failures WHERE fail_key = ? AND window_start >= ?",
                Long.class, key, fromMinute);
        return sum == null ? 0 : sum;
    }

    static String ipKey(String email, String ip) {
        return sha256("ip|" + normalize(email) + "|" + ip);
    }

    static String accountKey(String email) {
        return sha256("account|" + normalize(email));
    }

    private static String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
