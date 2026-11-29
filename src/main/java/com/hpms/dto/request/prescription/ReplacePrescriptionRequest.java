package com.hpms.dto.request.prescription;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request payload when creating a replacement prescription for a locked prescription (UC-PRES-04.7).
 *
 * @param replacementReason clinical justification why the existing prescription is superseded (>= 5 chars)
 */
public record ReplacePrescriptionRequest(
        @NotBlank(message = "Lý do thay thế đơn thuốc không được để trống")
        @Size(min = 5, max = 2000, message = "Lý do thay thế đơn thuốc phải có từ 5 đến 2000 ký tự")
        String replacementReason
) {
}
