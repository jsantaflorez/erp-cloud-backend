package com.erp.erp_cloud.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.LockedException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B5 (2026-12-02): failed-password lockout per e-mail + IP (V14). An attacker
 * from one IP must not lock the real user out from another IP.
 */
@Tag("integration")
@SpringBootTest
class LoginAttemptServiceIntegrationTest {

    private static final String ATTACKER_IP = "203.0.113.66";
    private static final String USER_IP = "198.51.100.7";
    private static final long MINUTE = 60_000L;
    private static final long T0 = 5_000L * MINUTE;

    @Autowired private LoginAttemptService service;
    @Autowired private JdbcTemplate jdbc;

    private final List<String> emails = new ArrayList<>();

    private String email() {
        String e = "bloqueo." + UUID.randomUUID() + "@prueba.zoru";
        emails.add(e);
        return e;
    }

    @AfterEach
    void cleanUp() {
        for (String e : emails) {
            jdbc.update("DELETE FROM auth_login_failures WHERE fail_key IN (?, ?, ?)",
                    LoginAttemptService.accountKey(e),
                    LoginAttemptService.ipKey(e, ATTACKER_IP),
                    LoginAttemptService.ipKey(e, USER_IP));
            for (int i = 0; i < 40; i++) {
                jdbc.update("DELETE FROM auth_login_failures WHERE fail_key = ?",
                        LoginAttemptService.ipKey(e, "10.9.8." + i));
            }
        }
    }

    @Test
    @DisplayName("5 errores desde una IP bloquean solo esa IP; el usuario real entra desde la suya")
    void lockIsPerIp() {
        String e = email();
        for (int i = 0; i < 5; i++) {
            service.recordFailure(e, ATTACKER_IP, T0 + i);
        }
        assertThatThrownBy(() -> service.assertNotBlocked(e, ATTACKER_IP, T0 + 10))
                .isInstanceOf(LockedException.class);
        assertThatCode(() -> service.assertNotBlocked(e, USER_IP, T0 + 10)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Los errores caducan: pasados 15 minutos la misma IP vuelve a intentar")
    void failuresExpire() {
        String e = email();
        for (int i = 0; i < 5; i++) {
            service.recordFailure(e, ATTACKER_IP, T0 + i);
        }
        assertThatThrownBy(() -> service.assertNotBlocked(e, ATTACKER_IP, T0 + 14 * MINUTE))
                .isInstanceOf(LockedException.class);
        assertThatCode(() -> service.assertNotBlocked(e, ATTACKER_IP, T0 + 15 * MINUTE))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("4 errores viejos no se suman a uno nuevo de otro día")
    void oldFailuresDoNotAccumulate() {
        String e = email();
        for (int i = 0; i < 4; i++) {
            service.recordFailure(e, USER_IP, T0 + i);
        }
        service.recordFailure(e, USER_IP, T0 + 24 * 60 * MINUTE);
        assertThatCode(() -> service.assertNotBlocked(e, USER_IP, T0 + 24 * 60 * MINUTE + 1))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("30 errores en una hora desde muchas IP bloquean el correo en todas")
    void accountWideLimit() {
        String e = email();
        for (int i = 0; i < 30; i++) {
            service.recordFailure(e, "10.9.8." + i, T0 + i * 1_000L);
        }
        assertThatThrownBy(() -> service.assertNotBlocked(e, USER_IP, T0 + 31 * 1_000L))
                .isInstanceOf(LockedException.class);
        // an hour after the first failures they no longer count
        assertThatCode(() -> service.assertNotBlocked(e, USER_IP, T0 + 61 * MINUTE))
                .doesNotThrowAnyException();
    }
}
