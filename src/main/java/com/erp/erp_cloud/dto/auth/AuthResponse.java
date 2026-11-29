package com.erp.erp_cloud.dto.auth;

import org.springframework.security.core.GrantedAuthority;

import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

/**
 * Access-session payload (login step 2 and company switch).
 * B2 (2026-11-26): also carries the user's {@code permissions} in the active
 * company (codes without the PERM_ prefix), so the screen shows only what the
 * backend will allow.
 */
public record AuthResponse(
        String token,
        String type,
        String email,
        String fullName,
        Long companyId,
        Set<String> roles,
        Set<String> permissions,
        long expiresIn
) {

    private static final String ROLE_PREFIX = "ROLE_";
    private static final String PERMISSION_PREFIX = "PERM_";

    /** Role codes (without ROLE_) from Spring authorities. */
    public static Set<String> rolesOf(Collection<? extends GrantedAuthority> authorities) {
        return stripped(authorities, ROLE_PREFIX);
    }

    /** Permission codes (without PERM_) from Spring authorities. */
    public static Set<String> permissionsOf(Collection<? extends GrantedAuthority> authorities) {
        return stripped(authorities, PERMISSION_PREFIX);
    }

    private static Set<String> stripped(Collection<? extends GrantedAuthority> authorities, String prefix) {
        Set<String> out = new TreeSet<>();
        if (authorities == null) return out;
        for (GrantedAuthority a : authorities) {
            String value = a.getAuthority();
            if (value != null && value.startsWith(prefix)) out.add(value.substring(prefix.length()));
        }
        return out;
    }
}
