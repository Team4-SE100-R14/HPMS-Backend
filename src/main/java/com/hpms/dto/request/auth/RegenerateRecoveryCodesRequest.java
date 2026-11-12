package com.hpms.dto.request.auth;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Step-up proof for replacing the recovery codes: the current password plus exactly one second factor, either
 * a fresh 6-digit authenticator code ({@code code}) or one unused recovery code ({@code recoveryCode}, for a
 * user whose authenticator is unavailable).
 */
public record RegenerateRecoveryCodesRequest(
        @NotBlank(message = "Mật khẩu hiện tại không được để trống")
        @Size(max = 128, message = "Mật khẩu tối đa 128 ký tự")
        String currentPassword,

        @Pattern(regexp = "\\d{6}", message = "Mã xác thực phải gồm đúng 6 chữ số")
        String code,

        @Pattern(regexp = "\\s*[A-Za-z0-9]{10}\\s*", message = "Mã khôi phục phải gồm đúng 10 ký tự chữ và số")
        String recoveryCode
) {

    @JsonIgnore
    @AssertTrue(message = "Cần cung cấp đúng một trong hai: mã xác thực 6 chữ số hoặc mã khôi phục")
    public boolean isExactlyOneSecondFactor() {
        return (code != null) != (recoveryCode != null);
    }

    /** Keeps the password and the codes out of accidental logging. */
    @Override
    public String toString() {
        return "RegenerateRecoveryCodesRequest[***]";
    }
}
