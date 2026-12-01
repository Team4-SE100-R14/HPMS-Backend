package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;

/**
 * The symptoms and the diagnoses of a visit (UC-EXAM-02): read what has been saved, and save a draft of it while the
 * visit is in progress. Neither changes the status of the visit.
 */
public interface EncounterExaminationService {

    /**
     * The patient, the visit and what has been saved of its examination. The doctor of the visit reads it while the
     * visit is in progress or awaiting results, and after it has been signed (read only). Every read is audited.
     *
     * @throws com.hpms.exception.AppException {@code ENC_009} when the account has no staff profile, {@code CLI_001}
     *         when the visit does not exist, {@code CLI_004} when the caller is not its doctor or it is not in a
     *         status the doctor reads
     */
    ExaminationResponse read(Caller caller, String encounterId);

    /**
     * Saves the fields that were sent, as a draft. Only the doctor of the visit may, and only while it is in progress.
     * Saving what is already saved changes and records nothing. A change is recorded in the audit log with the codes
     * before and after and the lengths of the texts, never the texts themselves.
     *
     * @throws com.hpms.exception.AppException {@code SYS_006} when nothing is sent or a length is out of range,
     *         {@code CLI_003} when a code is not in the catalog, {@code CLI_001} no such visit, {@code CLI_004} not the
     *         doctor of the visit, {@code CLI_002} the visit is signed and locked, {@code CLI_006} it is not in progress
     */
    ExaminationResponse save(Caller caller, String encounterId, SaveExaminationRequest request);
}
