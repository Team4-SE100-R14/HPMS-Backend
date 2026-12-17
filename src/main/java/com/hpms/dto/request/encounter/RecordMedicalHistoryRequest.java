package com.hpms.dto.request.encounter;

import com.hpms.constant.PatientConstants;
import com.hpms.enums.MedicalHistoryStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * A past or ongoing condition the examining doctor enters in the patient's record. Either a code of the ICD-10
 * catalog or a name is needed. With a code, the name is taken from the catalog and the one sent is ignored; a
 * condition without a code is never counted as a chronic disease.
 *
 * @param icd10Code     code chosen from the ICD-10 catalog, optional
 * @param conditionName name of the condition, needed only when there is no code
 * @param diagnosisDate day the condition was diagnosed
 * @param description   notes, optional
 * @param status        ONGOING, PAST or TREATED
 */
public record RecordMedicalHistoryRequest(
        @Size(max = 20, message = "Mã ICD-10 không hợp lệ")
        String icd10Code,

        @Size(max = PatientConstants.HEALTH_RECORD_NAME_MAX_LENGTH, message = "Tên bệnh quá dài")
        String conditionName,

        @NotNull(message = "Ngày chẩn đoán không được để trống")
        LocalDate diagnosisDate,

        @Size(max = PatientConstants.HEALTH_RECORD_NOTE_MAX_LENGTH, message = "Mô tả quá dài")
        String description,

        @NotNull(message = "Tình trạng bệnh không được để trống")
        MedicalHistoryStatus status
) {
}
