package com.hpms.service.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.inpatient.AdmitPatientRequest;
import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.exception.AppException;

/**
 * Admits the patient of the visit being examined as an inpatient. The admission signs the visit off and locks it,
 * and creates the inpatient record that waits for a bed, all in one transaction.
 */
public interface InpatientAdmissionService {

    /**
     * Admits the patient of a visit. Sent again with the same key and content, it returns the record the first
     * request created, as a replay.
     *
     * @param encounterId    the visit being examined
     * @param request        the treatment department, attending doctor and diagnosis
     * @param idempotencyKey the client's key for this request
     * @param actorUserId    the account of the examining doctor
     * @return the new inpatient record, or the one an earlier request with this key created
     * @throws AppException {@code CLI_011} a missing or malformed key, {@code CLI_001} no such visit,
     *         {@code CLI_004} not the examining doctor, {@code CLI_006} the visit is not in progress,
     *         {@code CLI_007} or {@code CLI_005} the examination is incomplete, {@code CLI_008} or {@code CLI_009}
     *         work is still open, {@code INP_001} the patient already has an open record, {@code INP_002} the
     *         department cannot take the patient, {@code INP_003} the doctor cannot be in charge, {@code CLI_003}
     *         the ICD-10 code is not in the catalog, {@code INP_005} the health record is locked, {@code INP_004}
     *         the key was used for another request
     */
    Idempotent<AdmissionResponse> admit(String encounterId, AdmitPatientRequest request, String idempotencyKey,
                                        String actorUserId);
}
