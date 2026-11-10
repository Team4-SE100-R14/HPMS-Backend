package com.hpms.dto.request.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The justification an administrator must give for locking an account or resetting its MFA. It is kept in
 * the audit trail, so it must not contain personal data.
 */
public record AccountReasonRequest(
        @NotBlank(message = "Lý do không được để trống")
        @Size(max = 500, message = "Lý do tối đa 500 ký tự")
        String reason
) {
}
