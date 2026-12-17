package com.hpms.dto.request.encounter;

import com.hpms.constant.PatientConstants;
import com.hpms.enums.MedicalHistoryStatus;
import jakarta.validation.constraints.Size;

/**
 * What the examining doctor changes of a recorded condition. At least one field must be sent; a field that is not
 * sent is left as it is. The disease itself and its diagnosis date cannot be changed.
 *
 * @param status      ONGOING, PAST or TREATED
 * @param description notes; an empty text clears them
 */
public record UpdateMedicalHistoryRequest(
        MedicalHistoryStatus status,

        @Size(max = PatientConstants.HEALTH_RECORD_NOTE_MAX_LENGTH, message = "Mô tả quá dài")
        String description
) {
}
