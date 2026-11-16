package com.hpms.dto.request.encounter;

import com.hpms.constant.EncounterConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Puts a patient in a life-threatening state at the head of the emergency queue before anyone has asked who they are.
 * The condition is the only thing the staff member types; the patient, the visit and the numbers are created by the
 * system.
 */
public record CodeRedRequest(
        @NotBlank(message = "Tình trạng bệnh nhân không được để trống")
        @Size(min = EncounterConstants.CHIEF_COMPLAINT_MIN,
                message = "Tình trạng bệnh nhân phải có ít nhất 3 ký tự")
        @Pattern(regexp = "(?s).{0,255}", message = "Tình trạng bệnh nhân tối đa 255 ký tự")
        String patientCondition
) {

    public CodeRedRequest {
        patientCondition = patientCondition == null ? null : patientCondition.strip();
    }
}
