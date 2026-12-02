package com.hpms.service.encounter;

import com.hpms.dto.response.encounter.MyEncounterResponse;

import java.util.List;

/** The visits a doctor has open, so that the doctor can open them again. */
public interface MyEncounterService {

    /**
     * The visits of the signed-in doctor that are in progress or awaiting results: the ones in progress first, then
     * the others, each group by the time the patient was called in. Only the doctor's own visits are read, and every
     * read is audited.
     *
     * @throws com.hpms.exception.AppException {@code ENC_009} when the account has no staff profile
     */
    List<MyEncounterResponse> listOpen(Caller caller);
}
