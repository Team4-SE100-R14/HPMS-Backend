package com.hpms.dto.request.prescription;

import com.hpms.constant.PrescriptionConstants;
import jakarta.validation.constraints.Size;

/**
 * Medication safety evaluation request (UC-PRES-04.5).
 * Doctors provide an optional clinical justification when overriding moderate/mild warnings.
 *
 * @param clinicalJustification medical rationale provided by the examining doctor when proceeding with warnings
 */
public record SafetyCheckRequest(
        @Size(max = PrescriptionConstants.JUSTIFICATION_MAX_LENGTH,
                message = "Lý do lâm sàng tối đa 1000 ký tự")
        String clinicalJustification
) {

    public SafetyCheckRequest {
        clinicalJustification = clinicalJustification == null || clinicalJustification.isBlank()
                ? null : clinicalJustification.strip();
    }
}
