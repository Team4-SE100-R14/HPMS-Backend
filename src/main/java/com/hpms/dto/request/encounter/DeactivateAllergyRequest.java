package com.hpms.dto.request.encounter;

import com.hpms.constant.PatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Why a recorded allergy no longer applies, for example because the wrong substance was entered. */
public record DeactivateAllergyRequest(
        @NotBlank(message = "Lý do ngưng không được để trống")
        @Size(max = PatientConstants.ALLERGY_DEACTIVATION_REASON_MAX_LENGTH, message = "Lý do ngưng quá dài")
        String reason
) {
}
