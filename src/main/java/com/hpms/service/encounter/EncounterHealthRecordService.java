package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;

/** The health record of the patient of a visit, read by the doctor who is examining that visit. */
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
}
