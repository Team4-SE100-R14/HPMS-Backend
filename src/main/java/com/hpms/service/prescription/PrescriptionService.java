package com.hpms.service.prescription;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.prescription.LockPrescriptionRequest;
import com.hpms.dto.request.prescription.ReplacePrescriptionRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.dto.response.prescription.PrescriptionWorkspaceResponse;
import com.hpms.exception.AppException;
import com.hpms.service.encounter.Caller;

/**
 * The electronic prescription of a visit (UC-PRES-04.1): open the workspace, then write, save and cancel a draft.
 * Only the examining doctor of the visit prescribes. Nothing reaches the database until the first save: adding,
 * changing and removing lines are done on the doctor's screen and sent in batch with the save.
 */
public interface PrescriptionService {

    /**
     * What the prescribing screen opens with (UC-PRES-04.1.a): the draft that was saved, if any, and the prescription
     * in force, if any. The doctor of the visit opens it while the visit is in progress or awaiting results, and reads
     * it after the visit was signed. Opening changes nothing; every open is audited.
     *
     * @param caller the authenticated user context
     * @param encounterId the encounter identifier
     * @return workspace state including draft and effective prescription
     * @throws AppException {@code ENC_009} when the account has no staff profile, {@code CLI_001}
     *         when the visit does not exist, {@code CLI_004} when the caller is not its doctor or it is not in a status
     *         the doctor reads
     */
    PrescriptionWorkspaceResponse openWorkspace(Caller caller, String encounterId);

    /**
     * The first save (UC-PRES-04.1.e): creates the draft with its lines, numbers it {@code DT-YY-xxxx} and stamps the date.
     * A visit has one prescription in force, so it is refused when the visit already has a draft or a locked prescription.
     * Sent again with the same key and content, it returns the draft the first request created, as a replay.
     *
     * @param caller the authenticated doctor
     * @param encounterId the encounter identifier
     * @param request the draft payload
     * @param idempotencyKey the client's key for this request, or {@code null} when it sends none
     * @return the created prescription, or the one an earlier request with this key created
     * @throws AppException {@code RX_009} no line, {@code RX_010} a medication that is not in the
     *         formulary or is out of use, {@code RX_006} the visit already has a prescription, {@code CLI_001} no such
     *         visit, {@code CLI_004} not the doctor of the visit, {@code CLI_002} the visit is signed, {@code CLI_006}
     *         it is not in progress, {@code CLI_011} a malformed key, {@code RX_017} a key used for another request
     */
    Idempotent<PrescriptionResponse> createDraft(Caller caller, String encounterId, SavePrescriptionRequest request,
                                                 String idempotencyKey);

    /**
     * Saves the draft again (UC-PRES-04.1.e): its instructions and lines become what the request says, with the lines
     * added, changed and removed to match. Saving what is already saved changes and records nothing, also when a new
     * line is sent again without the id the first save gave it.
     *
     * @param caller the authenticated doctor
     * @param prescriptionId the prescription identifier
     * @param request the updated draft payload
     * @return the saved prescription
     * @throws AppException as for {@link #createDraft}, and {@code RX_001} no such prescription,
     *         {@code RX_007} it is locked, {@code RX_008} it is cancelled, {@code RX_011} a line that is not its own
     */
    PrescriptionResponse saveDraft(Caller caller, String prescriptionId, SavePrescriptionRequest request);

    /**
     * Cancels a draft (UC-PRES-04.1.f): it is kept as cancelled and no longer counts as the prescription of the visit.
     * Only the doctor of the visit may cancel, and a locked prescription is never cancelled. Cancelling a cancelled
     * prescription again changes nothing and is answered as a replay.
     *
     * @param caller the authenticated doctor
     * @param prescriptionId the prescription identifier
     * @return the cancelled prescription
     * @throws AppException {@code RX_001} no such prescription, {@code CLI_004} not the doctor of the
     *         visit, {@code RX_007} it is locked
     */
    Idempotent<PrescriptionResponse> cancel(Caller caller, String prescriptionId);

    /**
     * Locks / signs a draft prescription (UC-PRES-04.6): converts status to LOCKED.
     * Enforces clinical safety rules:
     * - Requires a recorded safety check (RX_012).
     * - If BLOCK: refuses locking (RX_002 or RX_003).
     * - If WARNING: requires a clinical justification >= 5 chars (RX_013).
     * Once locked, the prescription is legally immutable and cannot be edited or cancelled. Locking it again is
     * answered as a replay, unless it carries a justification other than the one a warning was locked with
     * ({@code RX_007}).
     *
     * @param caller the authenticated doctor
     * @param prescriptionId the prescription identifier
     * @param request optional justification payload
     * @return the locked prescription
     */
    Idempotent<PrescriptionResponse> lock(Caller caller, String prescriptionId, LockPrescriptionRequest request);

    /**
     * Supersedes a locked prescription with a new draft replacement (UC-PRES-04.7).
     * Copies all lines from the parent prescription, associates parent_prescription_id,
     * and sets status to DRAFT so the clinician can edit lines and re-run safety checks.
     *
     * @param caller the authenticated doctor
     * @param prescriptionId the parent locked prescription identifier
     * @param request the replacement reason
     * @param idempotencyKey the client's key for this request, or {@code null} when it sends none
     * @return the created draft replacement, or the one an earlier request with this key created
     * @throws AppException {@code CLI_011} a malformed key, {@code RX_017} a key used for another request
     */
    Idempotent<PrescriptionResponse> replace(Caller caller, String prescriptionId, ReplacePrescriptionRequest request,
                                             String idempotencyKey);
}
