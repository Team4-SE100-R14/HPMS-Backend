package com.hpms.dto.request.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 6-digit TOTP code submitted during MFA setup confirmation or verification.
 */
public record MfaCodeRequest(
        @NotBlank(message = "Mã xác thực không được để trống")
        @Pattern(regexp = "\\d{6}", message = "Mã xác thực phải gồm đúng 6 chữ số")
        String code
) {
}
