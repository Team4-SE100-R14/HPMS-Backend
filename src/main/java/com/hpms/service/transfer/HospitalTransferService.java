package com.hpms.service.transfer;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.transfer.CancelTransferRequest;
import com.hpms.dto.request.transfer.SignTransferRequest;
import com.hpms.dto.response.transfer.HospitalTransferResponse;
import com.hpms.dto.response.transfer.TransferDraftResponse;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.service.encounter.Caller;

import java.util.List;

/**
 * The form that sends an outpatient to another hospital, handled by the doctor of the visit. Signing it closes
 * nothing: the patient is treated here until {@link HospitalTransferDepartureService} is told that the patient left.
 */
public interface HospitalTransferService {

    /** What the system fills in before the doctor writes the rest; refused in the same cases as {@link #sign}. */
    TransferDraftResponse prepare(Caller caller, String encounterId);

    /**
     * Signs the form with the medical summary of this moment. The same key with the same content is a replay.
     *
     * @throws com.hpms.exception.AppException {@code CLI_004} when the caller is not the doctor of the visit;
     *                                         {@code TRF_004} when the visit is not under way; {@code TRF_009} when
     *                                         the examination is incomplete; {@code TRF_002} when a form is in
     *                                         effect; {@code TRF_005} when the key was used for another content;
     *                                         {@code TRF_010} when an insured patient was not told of the coverage
     */
    Idempotent<TransferSummaryResponse> sign(Caller caller, String encounterId, SignTransferRequest request,
                                             String idempotencyKey);

    /** All forms of the visit, the latest first. */
    List<TransferSummaryResponse> list(Caller caller, String encounterId);

    /** The whole form, to read and to print; every reading is recorded in the audit trail. */
    HospitalTransferResponse view(Caller caller, String transferId);

    /** Withdraws a form in effect ({@code TRF_003} otherwise); the doctor may then sign another one. */
    TransferSummaryResponse cancel(Caller caller, String transferId, CancelTransferRequest request);
}
