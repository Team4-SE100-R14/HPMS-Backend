package com.hpms.dto.request.patient;

import jakarta.validation.constraints.Size;

/**
 * Self-service contact update from the patient portal. Clinical identity fields (full name, date of birth, gender,
 * citizen ID, health insurance number) are intentionally excluded and remain staff-verified only.
 */
public record UpdateOwnProfileRequest(
        String phoneNumber,
        @Size(max = 255, message = "Địa chỉ không được vượt quá 255 ký tự")
        String address,
        @Size(max = 100, message = "Tên người liên hệ khẩn cấp không được vượt quá 100 ký tự")
        String emergencyContactName,
        String emergencyContactPhone
) {
    public boolean isEmpty() {
        return phoneNumber == null && address == null
                && emergencyContactName == null && emergencyContactPhone == null;
    }
}
