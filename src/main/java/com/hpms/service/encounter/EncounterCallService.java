package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.CalledEncounterResponse;

/**
 * A doctor calls a waiting patient in to start the examination: the visit goes from waiting to in progress, the doctor
 * is recorded as the examining doctor with the time it started, and the screens of the department are told.
 */
public interface EncounterCallService {

    /**
     * @param caller      the doctor, as the token names them and their departments
     * @param encounterId the waiting visit to call in
     * @throws com.hpms.exception.AppException {@code ENC_009} (403) when the account has no staff profile,
     *         {@code CLI_001} (404) when the visit does not exist, {@code ENC_005} (403) when it is not one of the
     *         doctor's departments, {@code ENC_006} (409) when another doctor called it first, {@code ENC_007} (409)
     *         when it is not waiting, {@code ENC_008} (409) when the doctor is already examining a patient
     */
    CalledEncounterResponse callPatient(Caller caller, String encounterId);
}
