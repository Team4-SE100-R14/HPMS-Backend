package com.hpms.service.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.inpatient.DischargeRequest;
import com.hpms.dto.response.inpatient.DischargeResponse;
import com.hpms.service.encounter.Caller;

/** Closes the treatment of a patient: the record is discharged and locked, and the bed is freed for cleaning. */
public interface InpatientDischargeService {

    /**
     * Discharges the patient in one transaction. The same doctor sending the same texts for a record already
     * discharged gets the result back as a replay and nothing changes.
     *
     * @throws com.hpms.exception.AppException {@code INP_006} when the record is not found or is not the caller's;
     *                                         {@code INP_008} when the caller is not the doctor in charge;
     *                                         {@code INP_007} when the record is not under treatment;
     *                                         {@code INP_015} when the record and its bed no longer agree
     */
    Idempotent<DischargeResponse> discharge(Caller caller, String inpatientId, DischargeRequest request);
}
