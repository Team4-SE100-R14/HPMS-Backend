package com.hpms.support;

import com.hpms.constant.AuthConstants;
import com.hpms.enums.Role;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * Authenticated requests for controller slice tests, one per kind of token the application issues. Each gives the
 * authorities {@code SecurityConfig} would derive from that kind of token, so the URL rules and
 * {@code @PreAuthorize} checks run as they do in production.
 */
public final class TestTokens {

    public static final String USER_ID = "usr_test";
    public static final String SESSION_ID = "ses_test";
    public static final String TOKEN_ID = "jti_test";

    private TestTokens() {
    }

    /** A full access token (after the second factor) of a user with this role. */
    public static RequestPostProcessor access(Role role) {
        return jwt()
                .jwt(token -> token.subject(USER_ID).jti(TOKEN_ID)
                        .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                        .claim(AuthConstants.CLAIM_ROLE, role.name())
                        .claim(AuthConstants.CLAIM_SESSION_ID, SESSION_ID))
                .authorities(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_ACCESS),
                        new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    /** A full access token of a user with this role who belongs to these departments ({@code khoaPhongIds}). */
    public static RequestPostProcessor access(Role role, String... departments) {
        return jwt()
                .jwt(token -> token.subject(USER_ID).jti(TOKEN_ID)
                        .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                        .claim(AuthConstants.CLAIM_ROLE, role.name())
                        .claim(AuthConstants.CLAIM_SESSION_ID, SESSION_ID)
                        .claim(AuthConstants.CLAIM_DEPARTMENT_IDS, java.util.List.of(departments)))
                .authorities(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_ACCESS),
                        new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    /** The short-lived token of a login waiting for its second factor. */
    public static RequestPostProcessor mfaPending() {
        return jwt()
                .jwt(token -> token.subject(USER_ID).jti(TOKEN_ID)
                        .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_MFA_PENDING))
                .authorities(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_MFA_PENDING));
    }

    /** The restricted token of a user who must replace a temporary password first. */
    public static RequestPostProcessor passwordChangeOnly(Role role) {
        return jwt()
                .jwt(token -> token.subject(USER_ID).jti(TOKEN_ID)
                        .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                        .claim(AuthConstants.CLAIM_ROLE, role.name())
                        .claim(AuthConstants.CLAIM_SESSION_ID, SESSION_ID)
                        .claim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED, true))
                .authorities(new SimpleGrantedAuthority(AuthConstants.AUTHORITY_PASSWORD_CHANGE));
    }
}
