package com.hpms.service.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.service.encounter.Caller;

import java.util.List;

/** Gives a patient who waits for a bed one of the free beds of the department that treats the patient. */
public interface BedAllocationService {

    /**
     * The free beds of the department that treats the patient, by room and bed; empty when none is free.
     *
     * @throws com.hpms.exception.AppException {@code INP_006} when the record does not exist or belongs to a
     *                                         department the caller does not work in
     */
    List<BedCardResponse> listAvailableBeds(Caller caller, String inpatientId);

    /**
     * Gives the bed to the patient: the stay begins now, the bed is taken and the patient is under treatment, all in
     * one transaction. The same caller asking again for the bed the patient already has gets it back as a replay.
     */
    Idempotent<BedDetailResponse> allocateBed(Caller caller, String inpatientId, String bedId);
}
