package com.hpms.dto.response.account;


/**
 * The new account plus its temporary password, which is shown this once and cannot be retrieved later.
 */
public record StaffAccountCreatedResponse(StaffAccountResponse account, String temporaryPassword) {

    /** Keeps the password out of accidental logging. */
    @Override
    public String toString() {
        return "StaffAccountCreatedResponse[account=" + account + "]";
    }
}
