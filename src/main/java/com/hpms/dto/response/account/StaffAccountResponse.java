package com.hpms.dto.response.account;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * A staff member and the state of their login account. Identity numbers are only ever shown masked.
 */
public record StaffAccountResponse(
        String staffId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String address,
        String role,
        /** {@code ACTIVE}, {@code LOCKED}, or {@code NO_ACCOUNT} for a staff profile without a login. */
        String status,
        List<String> departmentCodes,
        String citizenIdMasked,
        String phoneNumberMasked,
        boolean mfaEnrolled,
        int recoveryCodesRemaining,
        boolean mustChangePassword,
        Instant lastLoginAt,
        Instant createdAt
) {
}
