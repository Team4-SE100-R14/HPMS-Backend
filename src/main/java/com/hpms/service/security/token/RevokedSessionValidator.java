package com.hpms.service.security.token;

import com.hpms.constant.AuthConstants;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Rejects access tokens whose session ({@code sid} claim) has been revoked. Tokens without a
 * {@code sid} (the short-lived {@code mfa_pending} token) are not affected.
 */
public class RevokedSessionValidator implements OAuth2TokenValidator<Jwt> {

    private static final OAuth2Error REVOKED =
            new OAuth2Error("invalid_token", "The session of this token has been revoked", null);

    private final TokenRevocationStore revocationStore;

    public RevokedSessionValidator(TokenRevocationStore revocationStore) {
        this.revocationStore = revocationStore;
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {
        String sessionId = jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID);
        if (sessionId != null && revocationStore.isSessionRevoked(sessionId)) {
            return OAuth2TokenValidatorResult.failure(REVOKED);
        }
        return OAuth2TokenValidatorResult.success();
    }
}
