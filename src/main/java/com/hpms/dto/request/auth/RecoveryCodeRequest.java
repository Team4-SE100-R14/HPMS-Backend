package com.hpms.dto.request.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Single-use 10-character backup recovery code.
 */
public record RecoveryCodeRequest(
        @NotBlank(message = "Mã khôi phục không được để trống")
        @Pattern(regexp = "\\s*[A-Za-z0-9]{10}\\s*", message = "Mã khôi phục phải gồm đúng 10 ký tự chữ và số")
        String recoveryCode
) {
}
