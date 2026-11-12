package com.hpms.dto.request.auth;

import com.hpms.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The user's current password and the one to replace it with. The new password must satisfy the password
 * policy; the current one is not policy-checked, it only has to match.
 */
public record ChangePasswordRequest(
        @NotBlank(message = "Mật khẩu hiện tại không được để trống")
        @Size(max = 128, message = "Mật khẩu hiện tại quá dài")
        String currentPassword,

        @NotBlank(message = "Mật khẩu mới không được để trống")
        @StrongPassword
        String newPassword
) {

    /** Keeps both passwords out of accidental logging. */
    @Override
    public String toString() {
        return "ChangePasswordRequest[]";
    }
}
