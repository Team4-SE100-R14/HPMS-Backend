package com.hpms.service.auth;

import com.hpms.dto.response.auth.RecoveryCodeStatusResponse;
import com.hpms.dto.response.auth.RecoveryCodesResponse;

/**
 * Reading and replacing a user's MFA recovery codes (UC-AUTH-03).
 */
public interface MfaRecoveryCodeService {

    /**
     * Throws away every existing recovery code and issues a new set, in one transaction.
     *
     * <p>The caller must prove who they are again: the current password plus exactly one of a fresh authenticator
     * {@code totpCode} or an unused {@code recoveryCode}. Any mismatch gives the same refusal, counts against the
     * same attempt budget as logging in, and leaves the existing codes untouched.
     *
     * @return the new codes in clear, to be shown once
     */
    RecoveryCodesResponse regenerate(String userId, String currentPassword, String totpCode, String recoveryCode);

    /**
     * Counts the caller's recovery codes that are still unused, read from the codes themselves.
     *
     * @return the unused count out of one full set, and whether MFA is set up at all
     */
    RecoveryCodeStatusResponse status(String userId);
}
