package com.hpms.service.transfer;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.transfer.ConfirmDepartureRequest;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.service.encounter.Caller;

/** Records that a patient has left for another hospital, which closes the visit. */
public interface HospitalTransferDepartureService {

    /**
     * Closes the form and the visit, and cancels the draft prescription, in one transaction. Confirming a departure
     * already recorded is a replay and changes nothing.
     *
     * @throws com.hpms.exception.AppException {@code TRF_001} when the form is not found; {@code CLI_004} when the
     *                                         caller is not the doctor of the visit; {@code TRF_003} when the form is
     *                                         cancelled; {@code TRF_008} when an emergency has no last check
     */
    Idempotent<TransferSummaryResponse> confirm(Caller caller, String transferId, ConfirmDepartureRequest request);
}
