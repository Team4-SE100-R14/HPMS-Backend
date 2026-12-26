package com.hpms.dto.response.auth;

import java.util.List;

/**
 * The signed-in account as the header and the security page show it.
 *
 * @param username    login name
 * @param fullName    name of the staff member or patient who owns the account; {@code null} for an account that
 *                    belongs to neither, such as an administrator
 * @param role        role of the account
 * @param departments departments a staff member works in; empty for a patient
 * @param mfaEnabled  whether the account has an authenticator set up
 * @param avatarUrl   short-lived signed URL for the user's avatar image, or {@code null} when unset
 */
public record CurrentAccountResponse(String username, String fullName, String role, List<DepartmentInfo> departments,
                                     boolean mfaEnabled, String avatarUrl) {

    public CurrentAccountResponse(String username, String fullName, String role, List<DepartmentInfo> departments,
                                  boolean mfaEnabled) {
        this(username, fullName, role, departments, mfaEnabled, null);
    }

    /** One department: its code, as in the token's {@code khoaPhongIds}, and its name. */
    public record DepartmentInfo(String code, String name) {
    }
}
