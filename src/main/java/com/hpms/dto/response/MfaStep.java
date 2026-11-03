package com.hpms.dto.response;

/**
 * Next action the client must take after a successful password check.
 */
public enum MfaStep {
    /** Account has no authenticator yet: show the QR code and confirm the first OTP. */
    MFA_SETUP,
    /** Account already enrolled: ask for the current OTP or a recovery code. */
    MFA_VERIFY
}
