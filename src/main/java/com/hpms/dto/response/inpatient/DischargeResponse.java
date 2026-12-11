package com.hpms.dto.response.inpatient;

import com.hpms.enums.BedStatus;

import java.time.Instant;

/**
 * The record after the patient was discharged: closed and locked, with the bed that was freed and the summary of the
 * treatment as it was written.
 */
public record DischargeResponse(
        String inpatientId,
        String status,
        Instant admissionDateTime,
        Instant dischargeDateTime,
        Instant lockedAt,
        ReleasedBed releasedBed,
        String conclusion,
        String dischargeCondition,
        String followUpInstructions
) {

    /** The bed the patient left, now under maintenance until a nurse confirms it ready. */
    public record ReleasedBed(String bedId, BedStatus bedStatus) {
    }
}
