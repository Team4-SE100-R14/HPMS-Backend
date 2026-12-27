package com.hpms.dto.response.account;

import java.time.Instant;

/**
 * The state of a patient's login and lifetime health record as an administrator sees it.
 * Identity fields are masked before being returned.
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
        Instant accountCreatedAt,
        String phoneNumberMasked,
        String citizenIdMasked,
        String healthRecordId,
        /** {@code ACTIVE}, {@code LOCKED}, or {@code null} if no health record exists. */
        String healthRecordStatus,
        String healthRecordLockReason,
        Instant healthRecordLockedAt
) {
    public PatientAccountAdminResponse(
            String patientCode,
            String fullName,
            String status,
            boolean mfaEnrolled,
            int recoveryCodesRemaining,
            boolean mustChangePassword,
            Instant lastLoginAt,
            Instant accountCreatedAt
    ) {
        this(patientCode, fullName, status, mfaEnrolled, recoveryCodesRemaining, mustChangePassword,
                lastLoginAt, accountCreatedAt, null, null, null, null, null, null);
    }

    public PatientAccountAdminResponse(
            String patientCode,
            String fullName,
            String status,
            boolean mfaEnrolled,
            int recoveryCodesRemaining,
            boolean mustChangePassword,
            Instant lastLoginAt,
            Instant accountCreatedAt,
            String phoneNumberMasked,
            String citizenIdMasked
    ) {
        this(patientCode, fullName, status, mfaEnrolled, recoveryCodesRemaining, mustChangePassword,
                lastLoginAt, accountCreatedAt, phoneNumberMasked, citizenIdMasked, null, null, null, null);
    }
}
