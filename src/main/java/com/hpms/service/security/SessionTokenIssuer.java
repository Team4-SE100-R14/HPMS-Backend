package com.hpms.service.security;

import com.hpms.dto.response.AuthTokenResponse;
import com.hpms.entity.auth.Session;
import com.hpms.entity.auth.UserAccount;
import com.hpms.repository.MedicalStaffRepository;
import com.hpms.repository.SessionRepository;
import com.hpms.service.IssuedTokens;
import com.hpms.util.AuthConstants;
import com.hpms.util.SecretTokenUtil;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Creates a fully authenticated session: persists the {@code session} row
 * (refresh token stored only
 * as a hash) and then signs the access token that points back to it. Shared by
 * every flow that
 * hands out a working session (login now, token refresh next).
 */
@Component
public class SessionTokenIssuer {

    private static final String ROLE_PATIENT = "PATIENT";

    private final SessionRepository sessionRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final JwtTokenService jwtTokenService;
    private final Clock clock;

    public SessionTokenIssuer(SessionRepository sessionRepository,
            MedicalStaffRepository medicalStaffRepository,
            JwtTokenService jwtTokenService,
            Clock clock) {
        this.sessionRepository = sessionRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.jwtTokenService = jwtTokenService;
        this.clock = clock;
    }

    /**
     * Issues a new session for the user.
     *
     * @param familyId family the new session joins; {@code null} starts a new
     *                 family, whose id is the
     *                 id of the session being created (the same convention as
     *                 legacy rows with no family)
     * @return tokens without recovery codes; callers that enrol MFA add them via
     *         {@link IssuedTokens#withRecoveryCodes}
     */
    @Transactional
    public IssuedTokens issue(UserAccount user, String familyId) {
        Instant now = clock.instant();
        String sessionId = "ses_" + UUID.randomUUID();
        String refreshToken = SecretTokenUtil.generateRefreshToken();

        // The row is saved before the token is signed so the token can carry the real
        // session id (sid).
        sessionRepository.save(Session.builder()
                .id(sessionId)
                .user(user)
                .refreshToken(SecretTokenUtil.sha256Hex(refreshToken))
                .createdAt(now)
                .expiredAt(now.plus(AuthConstants.REFRESH_TOKEN_TTL))
                .familyId(familyId != null ? familyId : sessionId)
                .build());

        List<String> departmentCodes = departmentCodesOf(user);
        boolean mustChangePassword = Boolean.TRUE.equals(user.getMustChangePassword());
        String accessToken = mustChangePassword
                ? jwtTokenService.issuePasswordChangeToken(user.getUserId(), user.getRole(), sessionId, departmentCodes)
                : jwtTokenService.issueAccessToken(user.getUserId(), user.getRole(), sessionId, departmentCodes);

        AuthTokenResponse body = new AuthTokenResponse(
                accessToken, "Bearer", AuthConstants.ACCESS_TOKEN_TTL.toSeconds(), user.getRole(), null,
                mustChangePassword);
        return new IssuedTokens(body, refreshToken, AuthConstants.REFRESH_TOKEN_TTL);
    }

    /**
     * Patients have no staff profile, so their department list is empty without a
     * database lookup.
     */
    private List<String> departmentCodesOf(UserAccount user) {
        if (ROLE_PATIENT.equals(user.getRole())) {
            return List.of();
        }
        return medicalStaffRepository.findDepartmentCodesByAccountId(user.getUserId());
    }
}
