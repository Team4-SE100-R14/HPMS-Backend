package com.hpms.service.auth;


/**
 * A user changing their own password.
 */
public interface PasswordService {

    /**
     * Replaces the password after checking the current one, clears the temporary-password flag and ends
     * every session of the user, so they sign in again with the new password. Repeated wrong current
     * passwords lock the account like repeated failed logins.
     */
    void changePassword(String userId, String currentPassword, String newPassword);
}
