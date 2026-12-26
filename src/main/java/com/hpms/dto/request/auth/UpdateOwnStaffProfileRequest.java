package com.hpms.dto.request.auth;

/**
 * Self-service update of a signed-in staff member's basic contact details.
 * Identity fields verified by hospital administration (full name, date of birth, CCCD, role, departments)
 * remain managed exclusively by Admin.
 */
public record UpdateOwnStaffProfileRequest(
        String phoneNumber,
        String address
) {
    public boolean isEmpty() {
        return phoneNumber == null && address == null;
    }
}
