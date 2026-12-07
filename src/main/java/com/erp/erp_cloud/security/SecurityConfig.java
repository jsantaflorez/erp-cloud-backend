package com.erp.erp_cloud.security;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    private final JwtAccessDeniedHandler jwtAccessDeniedHandler;

    // Injects the custom tenant-isolated identity resolver service
    private final CustomUserDetailsService userDetailsService;

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * Configures the explicit authentication manager blueprint.
     * Binds the custom multi-tenant UserDetailsService and BCrypt hash validator
     * together to eliminate fallback or misconfigured NoOp default states.
     */
    @Bean
    public AuthenticationProvider authenticationProvider() {
        // Spring Security 7 (B6): the UserDetailsService goes in the constructor
        DaoAuthenticationProvider authProvider = new DaoAuthenticationProvider(userDetailsService);
        authProvider.setPasswordEncoder(passwordEncoder());
        return authProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                // Injects dynamic CORS properties structure
                .cors(cors -> {})

                // Disables CSRF protection since our REST API uses stateless JWT authentication tokens
                .csrf(AbstractHttpConfigurer::disable)

                // Plugs custom exception entry points to handle clean JSON error formats
                .exceptionHandling(exception -> exception
                        .authenticationEntryPoint(jwtAuthenticationEntryPoint)
                        .accessDeniedHandler(jwtAccessDeniedHandler)
                )

                // Establishes a fully stateless environment execution model
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // Route access definition rules matching the filter exclusion logic
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        // C3: Cloud Scheduler -> relay. No user: protected by its own
                        // shared secret in PostingRelayController (X-Relay-Token).
                        .requestMatchers("/internal/posting-relay/**").permitAll()

                        // Secures advanced system metrics. Only users with master roles can access monitor fields
                        .requestMatchers("/actuator/**").hasAuthority("PERM_" + Perm.C_PLATFORM_ADMIN) // V27: platform administrator only
                        .requestMatchers("/swagger-ui/**", "/v3/api-docs/**").permitAll()

                        // B2 (2026-11-26): what each user may do under /api/v1 is
                        // decided per endpoint by its permission
                        // (@PreAuthorize(Perm.X), security/Perm.java), granted to
                        // roles in role_permissions (V10). The central "writer
                        // roles" rule is gone; EndpointPermissionCoverageTest
                        // fails if an endpoint declares no permission, so a new
                        // endpoint can't be left open by omission.

                        // All other business domains require valid authenticated credentials
                        .anyRequest().authenticated()
                );

        // Explicitly registers the customized data access authentication provider wireframe
        http.authenticationProvider(authenticationProvider());

        // Injects our custom JWT processing step right before the standard execution interceptor
        http.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}