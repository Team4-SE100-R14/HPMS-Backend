package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.RecordMedicalHistoryRequest;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;
import com.hpms.dto.response.encounter.RecordedMedicalHistoryResponse;

/** The health record of the patient of a visit, read and added to by the doctor who is examining that visit. */
public interface EncounterHealthRecordService {

    /**
     * Reads the allergies, the chronic diseases and the medical history of the patient of the visit. Only the doctor
     * examining the visit may read them, and every read is recorded in the audit log. A patient with no health record
     * gets an empty one, as the record should always exist.
     *
     * @throws com.hpms.exception.AppException when the caller has no staff profile, the visit does not exist, or the
     *         caller is not the doctor examining it
     */
    ExaminationHealthRecordResponse read(Caller caller, String encounterId);

    /**
     * Adds a drug allergy to the patient of the visit. A prescription the visit still has in draft must go through
     * the safety check again afterwards.
     *
     * @throws com.hpms.exception.AppException when the caller may not examine the visit, the date is not possible, or
     *         the same substance is already recorded with the same or a worse severity
     */
    RecordedAllergyResponse recordAllergy(Caller caller, String encounterId, RecordAllergyRequest request);

    /**
     * Adds a past or ongoing condition to the health record of the patient of the visit. With an ICD-10 code, the
     * name comes from the catalog.
     *
     * @throws com.hpms.exception.AppException when the caller may not examine the visit, the code is not in the
     *         catalog, the date is not possible, the record is locked, or the condition is already recorded
     */
    RecordedMedicalHistoryResponse recordMedicalHistory(Caller caller, String encounterId,
                                                        RecordMedicalHistoryRequest request);
}
