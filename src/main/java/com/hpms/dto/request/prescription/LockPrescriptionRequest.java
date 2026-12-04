package com.hpms.dto.request.prescription;

import com.hpms.constant.PrescriptionConstants;
import jakarta.validation.constraints.Size;

/**
 * Optional payload when locking / signing an electronic prescription (UC-PRES-04.6).
 *
 * @param clinicalJustification rationale when the latest safety evaluation produced a WARNING (>= 5 chars once
 *                              trimmed); blank text counts as no justification
 */
public record LockPrescriptionRequest(
        @Size(max = PrescriptionConstants.JUSTIFICATION_MAX_LENGTH, message = "Lý do chuyên môn tối đa 1000 ký tự")
        String clinicalJustification
) {

    /**
     * Trims before validation runs, as {@link SafetyCheckRequest} does, so the length limits apply to the text the
     * doctor wrote and not to surrounding whitespace.
     */
    public LockPrescriptionRequest {
        clinicalJustification = clinicalJustification == null || clinicalJustification.isBlank()
                ? null : clinicalJustification.strip();
    }
}
