package com.hpms.service.security.token;

import com.hpms.constant.AuthConstants;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Issues the two JWT flavours used by the login flow.
 */
@Component
public class JwtTokenService {

    private final JwtEncoder encoder;
    private final Clock clock;

    public JwtTokenService(JwtEncoder encoder, Clock clock) {
        this.encoder = encoder;
        this.clock = clock;
    }

    /**
     * Proof that the password step passed; carries no role and is only valid for
     * the MFA endpoints.
     */
    public String issueMfaPendingToken(String userId, String sessionId) {
        JwtClaimsSet claims = baseClaims(userId, AuthConstants.MFA_SESSION_TTL)
                .id(sessionId)
                .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_MFA_PENDING)
                .build();
        return encode(claims);
    }

    /**
     * Fully authenticated access token carrying the RBAC role.
     *
     * @param sessionId       id of the {@code session} row this token belongs to
     *                        ({@code sid}), for revocation by session
     */
    
    public String issueAccessToken(String userId, String role, String sessionId, List<String> departmentCodes) {
        return encode(accessClaims(userId, role, sessionId, departmentCodes).build());
    }

    /**
     * Access token for a user who still holds a temporary password. It looks like a normal one but carries
     * {@code pwd_change_required}, which {@code SecurityConfig} turns into permission to change the password
     * or log out and nothing else.
     */
    public String issuePasswordChangeToken(String userId, String role, String sessionId,
                                           List<String> departmentCodes) {
        return encode(accessClaims(userId, role, sessionId, departmentCodes)
                .claim(AuthConstants.CLAIM_PASSWORD_CHANGE_REQUIRED, true)
                .build());
    }

    private JwtClaimsSet.Builder accessClaims(String userId, String role, String sessionId,
                                              List<String> departmentCodes) {
        return baseClaims(userId, AuthConstants.ACCESS_TOKEN_TTL)
                .id(UUID.randomUUID().toString())
                .claim(AuthConstants.CLAIM_TOKEN_TYPE, AuthConstants.TOKEN_TYPE_ACCESS)
                .claim(AuthConstants.CLAIM_ROLE, role)
                .claim(AuthConstants.CLAIM_SESSION_ID, sessionId)
                .claim(AuthConstants.CLAIM_DEPARTMENT_IDS, List.copyOf(departmentCodes));
    }

    private JwtClaimsSet.Builder baseClaims(String userId, Duration ttl) {
        Instant now = clock.instant();
        return JwtClaimsSet.builder()
                .issuer(AuthConstants.JWT_ISSUER)
                .subject(userId)
                .issuedAt(now)
                .expiresAt(now.plus(ttl));
    }

    private String encode(JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
