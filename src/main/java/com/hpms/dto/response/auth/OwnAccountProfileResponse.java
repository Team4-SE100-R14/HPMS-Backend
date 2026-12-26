package com.hpms.dto.response.auth;

import java.time.LocalDate;
import java.util.List;

/**
 * Self-service profile view for any signed-in staff account (including Admin without a medical_staff row).
 */
public record OwnAccountProfileResponse(
        String userId,
        String username,
        String role,
        String staffId,
        String fullName,
        LocalDate dateOfBirth,
        String gender,
        String citizenIdMasked,
        String phoneNumberMasked,
        String address,
        List<CurrentAccountResponse.DepartmentInfo> departments,
        String avatarUrl,
        boolean editableContact,
        boolean mfaEnabled
) {
}
