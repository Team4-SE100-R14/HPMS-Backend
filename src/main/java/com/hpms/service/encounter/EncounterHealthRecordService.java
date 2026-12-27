package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.DeactivateAllergyRequest;
import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.RecordMedicalHistoryRequest;
import com.hpms.dto.request.encounter.UpdateBloodProfileRequest;
import com.hpms.dto.request.encounter.UpdateMedicalHistoryRequest;
import com.hpms.dto.response.encounter.BloodProfileResponse;
import com.hpms.dto.response.encounter.DeactivatedAllergyResponse;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.MedicalHistoryEntryResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;

/** The health record of the patient of a visit, read and kept up to date by the doctor who is examining that visit. */
public interface EncounterHealthRecordService {

    /**
     * Reads the allergies and the medical history of the patient of the visit. Only the doctor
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
    MedicalHistoryEntryResponse recordMedicalHistory(Caller caller, String encounterId,
                                                     RecordMedicalHistoryRequest request);

    /**
     * Stops a recorded allergy from applying, for example when it was entered by mistake. The entry is kept with the
     * doctor, the time and the reason. A prescription the visit still has in draft must go through the safety check
     * again afterwards.
     *
     * @throws com.hpms.exception.AppException when the caller may not examine the visit, or the patient has no such
     *         allergy that still applies
     */
    DeactivatedAllergyResponse deactivateAllergy(Caller caller, String encounterId, String allergyId,
                                                 DeactivateAllergyRequest request);

    /**
     * Changes the status or the notes of a recorded condition, whichever doctor recorded it.
     *
     * @throws com.hpms.exception.AppException when the caller may not examine the visit, nothing is sent, the patient
     *         has no such condition, the record is locked, or the same disease is already ongoing in another entry
     */
    MedicalHistoryEntryResponse updateMedicalHistory(Caller caller, String encounterId, String historyId,
                                                     UpdateMedicalHistoryRequest request);

    /**
     * Updates the ABO blood type and Rh factor on the patient's lifetime health record.
     *
     * @throws com.hpms.exception.AppException when the caller may not examine the visit, values are invalid, or
     *         the health record is locked
     */
    BloodProfileResponse updateBloodProfile(Caller caller, String encounterId, UpdateBloodProfileRequest request);
}
