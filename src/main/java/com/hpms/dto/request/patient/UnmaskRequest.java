package com.hpms.dto.request;

import com.hpms.service.security.pii.PiiField;
import jakarta.validation.constraints.NotNull;

/**
 * The single attribute of a patient to reveal: {@code CITIZEN_ID}, {@code PHONE_NUMBER} or
 * {@code EMERGENCY_CONTACT_PHONE}.
 */
public record UnmaskRequest(
        @NotNull(message = "Thuộc tính cần xem không được để trống")
        PiiField attribute
) {
}
