package com.hpms.dto.request.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request body sent when unlocking a locked workstation screen (UC-AUTH-04).
 */
public record WorkstationUnlockRequest(
        @NotBlank(message = "Vui lòng nhập mật khẩu để mở khóa")
        @Size(max = 128, message = "Mật khẩu không hợp lệ")
        String password
) {

    /** Masks the password in logs and diagnostics. */
    @Override
    public String toString() {
        return "WorkstationUnlockRequest[***]";
    }
}
