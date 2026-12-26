package com.hpms.service.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.service.encounter.Caller;

/** Moves a patient under treatment from the bed they lie in to another free bed of the same department. */
public interface BedTransferService {

    /**
     * Ends the stay in the current bed, begins one in the target bed and puts the current bed under maintenance, all
     * in one transaction. When {@code expectedSourceBedId} is given and the patient is no longer in that bed, the
     * request is refused with {@code INP_015} so concurrent transfers from the same bed cannot chain into two hops.
     * The same caller asking again for the bed the patient was already moved to gets it back as a replay.
     *
     * @return the target bed with the patient in it
     */
    Idempotent<BedDetailResponse> transferBed(Caller caller, String inpatientId, String expectedSourceBedId,
                                              String targetBedId, String reason);

    /** Overload without an expected source bed guard. */
    default Idempotent<BedDetailResponse> transferBed(Caller caller, String inpatientId, String targetBedId,
                                                      String reason) {
        return transferBed(caller, inpatientId, null, targetBedId, reason);
    }
}
