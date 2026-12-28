package com.hpms.dto.request.encounter;

import com.hpms.constant.ClinicalConstants;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * What a doctor saves of an examination while the visit is in progress (UC-EXAM-02): the same request serves the
 * automatic draft save and the manual one, and may be sent again with the same content any number of times.
 *
 * <p>Every field is optional, at least one must be sent. A field that is not sent is left as it is; a field that is
 * sent replaces what was saved. For the symptoms and the two primary codes an empty text clears the field; for the
 * secondary diagnosis lists an empty list clears all secondary diagnoses for that stage.
 *
 * <p>Diagnoses are given only as codes of the ICD-10 catalog; their names are taken from the catalog, never from the
 * request, so a diagnosis typed as free text cannot be saved.
 *
 * @param chiefComplaint                 reason for the visit (LyDoKham)
 * @param clinicalSymptoms               clinical symptoms (TrieuChungLamSang)
 * @param preliminaryIcd10Code           primary preliminary ICD-10 diagnosis code
 * @param finalIcd10Code                 primary final ICD-10 diagnosis code, required at sign-off
 * @param secondaryPreliminaryIcd10Codes optional secondary/comorbid preliminary ICD-10 codes (up to 10)
 * @param secondaryFinalIcd10Codes       optional secondary/comorbid final ICD-10 codes (up to 10)
 */
public record SaveExaminationRequest(
        @Size(max = 1000, message = "Lý do khám quá dài")
        String chiefComplaint,
        @Size(max = 10000, message = "Triệu chứng lâm sàng quá dài")
        String clinicalSymptoms,
        @Size(max = 20, message = "Mã chẩn đoán sơ bộ không hợp lệ")
        String preliminaryIcd10Code,
        @Size(max = 20, message = "Mã chẩn đoán xác định không hợp lệ")
        String finalIcd10Code,
        @Size(max = ClinicalConstants.MAX_SECONDARY_DIAGNOSES,
                message = "Tối đa " + ClinicalConstants.MAX_SECONDARY_DIAGNOSES + " chẩn đoán sơ bộ kèm theo")
        List<@Size(max = 20, message = "Mã chẩn đoán sơ bộ kèm theo không hợp lệ") String> secondaryPreliminaryIcd10Codes,
        @Size(max = ClinicalConstants.MAX_SECONDARY_DIAGNOSES,
                message = "Tối đa " + ClinicalConstants.MAX_SECONDARY_DIAGNOSES + " chẩn đoán xác định kèm theo")
        List<@Size(max = 20, message = "Mã chẩn đoán xác định kèm theo không hợp lệ") String> secondaryFinalIcd10Codes
) {
    public SaveExaminationRequest(String chiefComplaint, String clinicalSymptoms,
                                  String preliminaryIcd10Code, String finalIcd10Code) {
        this(chiefComplaint, clinicalSymptoms, preliminaryIcd10Code, finalIcd10Code, null, null);
    }
}
