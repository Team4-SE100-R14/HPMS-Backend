package com.hpms.dto.request.encounter;

import com.hpms.constant.PatientConstants;
import com.hpms.enums.AllergySeverity;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * A drug allergy the examining doctor enters in the patient's record.
 *
 * @param activeIngredient      substance the patient is allergic to
 * @param severity              MILD, MODERATE, SEVERE or ANAPHYLAXIS
 * @param clinicalManifestation what the reaction looked like, optional
 * @param recordedDate          day the allergy was recorded, today when it is not sent
 */
public record RecordAllergyRequest(
        @NotBlank(message = "Hoạt chất dị ứng không được để trống")
        @Size(max = PatientConstants.HEALTH_RECORD_NAME_MAX_LENGTH, message = "Hoạt chất dị ứng quá dài")
        String activeIngredient,

        @NotNull(message = "Mức độ dị ứng không được để trống")
        AllergySeverity severity,

        @Size(max = PatientConstants.HEALTH_RECORD_NOTE_MAX_LENGTH, message = "Biểu hiện lâm sàng quá dài")
        String clinicalManifestation,

        LocalDate recordedDate
) {
}
