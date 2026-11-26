package com.hpms.service.auth;

import com.hpms.dto.request.auth.LoginRequest;
import com.hpms.enums.LoginAudience;
import com.hpms.dto.response.auth.LoginResponse;
import com.hpms.dto.response.auth.MfaSetupResponse;

/**
 * Login and multi-factor authentication.
 *
 * <p>Flow: {@link #login} verifies the password and returns an {@code mfa_pending} token; the
 * MFA methods take that token's subject ({@code userId}) and id ({@code sessionId}) and, once the
 * second factor passes, return a fully authenticated session.
 */
public interface AuthService {

    /** Step 1: checks lockout, status and password; never issues a working session. */
    /**
     * Step 1: checks the password and returns a short-lived token for the second factor.
     *
     * @param audience the group whose route the request came in at. An account of the other group is refused exactly
     *                 as a wrong password is (same error, counted as a failed attempt), so nobody can tell from the
     *                 answer which group an account is in
     */
    LoginResponse login(LoginAudience audience, LoginRequest request);

    /** Step 2a (first login): generates a TOTP secret, held temporarily until confirmed. */
    MfaSetupResponse beginMfaSetup(String userId, String sessionId);

    /** Step 2a: confirms the first OTP, persists the secret, issues recovery codes and the session. */
    IssuedTokens confirmMfaSetup(String userId, String sessionId, String code);

    /** Step 2b: verifies a TOTP code for an already-enrolled account. */
    IssuedTokens verifyMfa(String userId, String sessionId, String code);

    /** Step 2b alternative: verifies a single-use recovery code. */
    IssuedTokens verifyRecoveryCode(String userId, String sessionId, String recoveryCode);
}
