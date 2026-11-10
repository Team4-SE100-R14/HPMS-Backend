package com.hpms.dto.response.account;


/**
 * A new temporary password for a staff member, shown once. The user must replace it at the next login.
 */
public record TemporaryPasswordResponse(String staffId, String temporaryPassword) {

    /** Keeps the password out of accidental logging. */
    @Override
    public String toString() {
        return "TemporaryPasswordResponse[staffId=" + staffId + "]";
    }
}
