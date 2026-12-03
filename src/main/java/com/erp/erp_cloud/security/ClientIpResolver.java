package com.erp.erp_cloud.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * The client's IP as our own infrastructure saw it (Bloque 0.6 / F1-26).
 * Shared by the per-IP rate limit (AuthRateLimitFilter) and, since B5
 * (2026-12-02), by the failed-login lockout (LoginAttemptService).
 *
 * With trust-forwarded-for, X-Forwarded-For is read from the RIGHT: each of
 * our proxies appends one entry, so the client is the entry trusted-proxy-hops
 * positions from the end. Whatever a client writes in the header lands to the
 * left of that and is ignored.
 */
@Component
public class ClientIpResolver {

    /** Used when there is no HTTP request at hand (tests, background calls). */
    public static final String UNKNOWN = "unknown";

    private final boolean trustForwardedFor;
    private final int trustedProxyHops;

    public ClientIpResolver(
            @Value("${app.security.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor,
            @Value("${app.security.rate-limit.trusted-proxy-hops:1}") int trustedProxyHops) {
        this.trustForwardedFor = trustForwardedFor;
        this.trustedProxyHops = Math.max(1, trustedProxyHops);
    }

    public String resolve(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String[] hops = forwarded.split(",");
                // A header shorter than trustedProxyHops means the request did
                // not come through all our proxies; fall back to the leftmost
                // entry we have rather than to nothing.
                int index = Math.max(0, hops.length - trustedProxyHops);
                String ip = hops[index].trim();
                if (!ip.isEmpty()) {
                    return ip;
                }
            }
        }
        return request.getRemoteAddr();
    }

    /** IP of the HTTP request being served on this thread, or {@link #UNKNOWN}. */
    public String currentRequestIp() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return resolve(servlet.getRequest());
        }
        return UNKNOWN;
    }
}
