package com.hpms.dto.request.encounter;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Registers a visit at the reception desk (UC-ADM-03): which patient, why they came and whether it is an emergency.
 * The department is not chosen by the caller; it follows from the classification.
 *
 * @param patientId     code of a patient found or registered earlier ({@code BN-YY-xxxx})
 * @param chiefComplaint reason for the visit, 3 to 255 characters once the edges are trimmed
 * @param acuityCategory {@code EMERGENCY} or {@code NON_EMERGENCY}; nothing else is accepted
 */
public record CreateEncounterRequest(
        @NotBlank(message = "Vui lòng chọn bệnh nhân")
        @Size(max = 50, message = "Mã bệnh nhân tối đa 50 ký tự")
        String patientId,

        @NotBlank(message = "Vui lòng nhập lý do khám (tối thiểu 3 ký tự).")
        @Size(min = 3, message = "Vui lòng nhập lý do khám (tối thiểu 3 ký tự).")
        @Pattern(regexp = "(?s).{0,255}", message = "Lý do khám tối đa 255 ký tự")
        String chiefComplaint,

        @NotNull(message = "Vui lòng chọn mức độ ưu tiên: Cấp cứu hoặc Không cấp cứu")
        @Pattern(regexp = "EMERGENCY|NON_EMERGENCY",
                message = "Mức độ ưu tiên phải là EMERGENCY hoặc NON_EMERGENCY")
        String acuityCategory
) {

    /** Trims the edges before validation, so a reason made of spaces and one letter counts as one letter. */
    public CreateEncounterRequest {
        patientId = patientId == null ? null : patientId.strip();
        chiefComplaint = chiefComplaint == null ? null : chiefComplaint.strip();
    }
}
