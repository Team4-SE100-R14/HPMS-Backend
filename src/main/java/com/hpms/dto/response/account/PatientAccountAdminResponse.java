package com.hpms.dto.response.account;

import java.time.Instant;

/**
 * The state of a patient's login as an administrator sees it. No identity data is included.
 */
public record PatientAccountAdminResponse(
        String patientCode,
        String fullName,
        /** {@code ACTIVE}, {@code LOCKED}, or {@code NO_ACCOUNT} when the patient has not opened a login. */
        String status,
        boolean mfaEnrolled,
        int recoveryCodesRemaining,
        boolean mustChangePassword,
        Instant lastLoginAt,
        Instant accountCreatedAt
) {
}
