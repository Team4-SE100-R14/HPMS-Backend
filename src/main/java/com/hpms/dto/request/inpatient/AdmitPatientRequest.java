package com.hpms.dto.request.inpatient;

import com.hpms.constant.InpatientConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * An order to admit the patient of the visit being examined as an inpatient. The edges of every text are trimmed
 * before the limits are checked, so a diagnosis padded with spaces does not pass the minimum length.
 *
 * @param treatmentDepartmentCode the inpatient department that will treat the patient
 * @param attendingDoctorId       the doctor in charge of the patient ({@code staffId}); must work in that department
 * @param admissionDiagnosis      why the patient is admitted, 5 to 500 characters
 * @param icd10Code               the ICD-10 code of the diagnosis, chosen from the catalog
 */
public record AdmitPatientRequest(
        @NotBlank(message = "Vui lòng chọn khoa điều trị")
        @Size(max = InpatientConstants.CODE_MAX_LENGTH, message = "Mã khoa điều trị tối đa 50 ký tự")
        String treatmentDepartmentCode,
        @NotBlank(message = "Vui lòng chọn bác sĩ phụ trách")
        @Size(max = InpatientConstants.CODE_MAX_LENGTH, message = "Mã bác sĩ phụ trách tối đa 50 ký tự")
        String attendingDoctorId,
        @NotBlank(message = "Vui lòng nhập chẩn đoán nhập viện (tối thiểu 5 ký tự)")
        @Size(min = InpatientConstants.DIAGNOSIS_MIN_LENGTH, max = InpatientConstants.DIAGNOSIS_MAX_LENGTH,
                message = "Chẩn đoán nhập viện phải từ 5 đến 500 ký tự")
        String admissionDiagnosis,
        @NotBlank(message = "Vui lòng chọn mã chẩn đoán ICD-10")
        @Size(max = InpatientConstants.ICD10_CODE_MAX_LENGTH, message = "Mã ICD-10 tối đa 20 ký tự")
        String icd10Code
) {

    /** Trims the edges before validation. */
    public AdmitPatientRequest {
        treatmentDepartmentCode = strip(treatmentDepartmentCode);
        attendingDoctorId = strip(attendingDoctorId);
        admissionDiagnosis = strip(admissionDiagnosis);
        icd10Code = strip(icd10Code);
    }

    private static String strip(String text) {
        return text == null ? null : text.strip();
    }
}
