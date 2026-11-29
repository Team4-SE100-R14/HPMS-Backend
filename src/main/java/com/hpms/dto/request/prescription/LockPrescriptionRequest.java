package com.hpms.dto.request.prescription;

import jakarta.validation.constraints.Size;

/**
 * Optional payload when locking / signing an electronic prescription (UC-PRES-04.6).
 *
 * @param clinicalJustification rationale when the latest safety evaluation produced a WARNING (>= 5 chars)
 */
public record LockPrescriptionRequest(
        @Size(max = 1000, message = "Lý do chuyên môn tối đa 1000 ký tự")
        String clinicalJustification
) {
}
