package com.hpms.dto.request.encounter;

import com.hpms.constant.ClinicalConstants;
import com.hpms.enums.EncounterDisposition;
import jakarta.validation.constraints.Size;

/**
 * The final treatment conclusion (KetLuanDieuTri) a doctor signs the encounter off with. Emptiness is checked by
 * the service, which answers with the specific sign-off error, not a generic validation error. The symptoms and
 * the ICD-10 diagnosis are read from the encounter, where UC-EXAM-02 saved them. The disposition is optional so that
 * existing clients keep working; without it the encounter is counted as unclassified by UC-REPORT-01A.
 */
public record SignOffRequest(
        @Size(max = ClinicalConstants.CONCLUSION_MAX,
                message = "Kết luận điều trị tối đa " + ClinicalConstants.CONCLUSION_MAX + " ký tự")
        String treatmentConclusion,
        EncounterDisposition disposition,
        @Size(max = 20, message = "Mã ICD-10 không hợp lệ")
        String expectedFinalIcd10Code
) {

    public SignOffRequest {
        expectedFinalIcd10Code = (expectedFinalIcd10Code == null || expectedFinalIcd10Code.isBlank())
                ? null
                : expectedFinalIcd10Code.strip();
    }

    public SignOffRequest(String treatmentConclusion) {
        this(treatmentConclusion, null, null);
    }

    public SignOffRequest(String treatmentConclusion, EncounterDisposition disposition) {
        this(treatmentConclusion, disposition, null);
    }
}
