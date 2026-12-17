package com.hpms.config;

import com.hpms.constant.AuthConstants;
import com.hpms.enums.Role;
import com.hpms.service.security.ticket.StreamTicketService;
import com.hpms.service.security.workstation.WorkstationLockGuard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Spring Security configuration for HPMS backend service.
 * Configures HTTP security filter chain, stateless session management,
 * Cross-Origin Resource Sharing (CORS), JWT bearer authentication and URL authorization rules.
 *
 * <p>Two kinds of JWT are accepted: a short-lived {@code mfa_pending} token (only valid on
 * {@code /api/v1/auth/mfa/**}) and a full {@code access} token (required everywhere else). The two SSE stream URLs
 * also accept a one-time {@code ?ticket=} in place of the Bearer header (see {@link StreamTicketFilter}).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JsonAuthErrorHandler errorHandler,
                                                   StreamTicketService streamTicketService,
                                                   WorkstationLockGuard workstationLockGuard) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // the ticket sits in the URL, so it must not leak to other sites through the Referer header
                .headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER)))
                // before the bearer filter: a stream URL with a ticket has no Authorization header to read
                .addFilterBefore(new StreamTicketFilter(streamTicketService, errorHandler),
                        BearerTokenAuthenticationFilter.class)
                // after the bearer filter: rejects tokens whose workstation screen is temporarily locked
                .addFilterAfter(new WorkstationLockFilter(workstationLockGuard),
                        BearerTokenAuthenticationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errorHandler)
                        .accessDeniedHandler(errorHandler))
                .authorizeHttpRequests(authorize -> authorize
                        // 1. Public endpoints
                        .requestMatchers(
                                "/api/v1/auth/staff/login",
                                "/api/v1/auth/patient/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/public/**",
                                // machine-to-machine data-lake feed: authenticated by its own shared-secret header,
                                // validated inside AnalyticsExtractController
                                "/api/v1/analytics/incremental",
                                // machine-to-machine pipeline callback: same pattern, validated in
                                // AiReportCallbackController
                                "/api/v1/analytics/ai-report/*/callback",
                                "/actuator/**",
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html"
                        ).permitAll()
                        // Workstation status & unlock accept either an active token or the HttpOnly refresh cookie
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/workstation/status").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/workstation/unlock").permitAll()
                        // 2. A user on a temporary password may change it or log out, nothing else
                        .requestMatchers("/api/v1/auth/change-password")
                        .hasAnyAuthority(AuthConstants.AUTHORITY_ACCESS, AuthConstants.AUTHORITY_PASSWORD_CHANGE)
                        // Logout without a token is let through: the refresh cookie then identifies the session
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout")
                        .access(AuthorizationManagers.anyOf(
                                AuthorityAuthorizationManager.hasAnyAuthority(
                                        AuthConstants.AUTHORITY_ACCESS, AuthConstants.AUTHORITY_PASSWORD_CHANGE),
                                AuthenticatedAuthorizationManager.anonymous()))
                        // 2a. Regenerating recovery codes needs a full (post-MFA) access token. It sits under /mfa/ but
                        // must be listed before the broader /mfa/** rule below, which accepts only the mfa_pending token.
                        .requestMatchers("/api/v1/auth/mfa/recovery-codes/**")
                        .hasAuthority(AuthConstants.AUTHORITY_ACCESS)
                        // 2b. MFA step: only the short-lived mfa_pending token is accepted
                        .requestMatchers("/api/v1/auth/mfa/**").hasAuthority(AuthConstants.AUTHORITY_MFA_PENDING)
                        // 3. Clinical encounters and vital telemetry (Doctor & Nurse roles)
                        .requestMatchers("/api/v1/clinical/**").hasAnyRole(Role.DOCTOR.name(), Role.NURSE.name())
                        // 4. Patient portal endpoints
                        .requestMatchers("/api/v1/patient/**").hasRole(Role.PATIENT.name())
                        // 5. System administration endpoints
                        .requestMatchers("/api/v1/admin/**").hasRole(Role.ADMIN.name())
                        // 6. Any other request requires a fully authenticated (post-MFA) access token
                        .anyRequest().hasAuthority(AuthConstants.AUTHORITY_ACCESS)
                );

        return http.build();
    }

    /**
     * New passwords are hashed with Argon2id. Hashes without a {@code {id}} prefix
     * (the seeded BCrypt accounts) are still verified with BCrypt.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        Map<String, PasswordEncoder> encoders = Map.of(
                "argon2", Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8(),
                "bcrypt", new BCryptPasswordEncoder()
        );
        DelegatingPasswordEncoder delegating = new DelegatingPasswordEncoder("argon2", encoders);
        delegating.setDefaultPasswordEncoderForMatches(new BCryptPasswordEncoder());
        return delegating;
    }

    private JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(SecurityConfig::authoritiesOf);
        return converter;
    }

    static Collection<GrantedAuthority> authoritiesOf(Jwt jwt) {
        String type = jwt.getClaimAsString(AuthConstants.CLAIM_TOKEN_TYPE);
        if (AuthConstants.TOKEN_TYPE_MFA_PENDING.equals(type)) {
            return List.of(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_MFA_PENDING));
        }
        if (AuthConstants.TOKEN_TYPE_ACCESS.equals(type)) {
            if (Boolean.TRUE.equals(jwt.getClaim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED))) {
                // No role and no general access until the temporary password has been replaced
                return List.of(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_PASSWORD_CHANGE));
            }
            String role = jwt.getClaimAsString(AuthConstants.CLAIM_ROLE);
            return List.of(
                    new SimpleGrantedAuthority(AuthConstants.AUTHORITY_ACCESS),
                    new SimpleGrantedAuthority("ROLE_" + role));
        }
        return List.of();
    }
}
