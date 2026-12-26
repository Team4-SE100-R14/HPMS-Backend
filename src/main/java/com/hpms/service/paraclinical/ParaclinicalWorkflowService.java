package com.hpms.service.paraclinical;

import com.hpms.common.Idempotent;
import com.hpms.dto.request.paraclinical.SaveResultRequest;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailUpdateResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.enums.ParaclinicalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * The technician's side of paraclinical work: the worklist and intake (UC-CLS-02), and result entry (UC-CLS-03).
 * Every service line is its own unit of work, so technicians in different rooms work in parallel; only lines of the
 * same order briefly queue behind each other while the order's status is recalculated.
 */
public interface ParaclinicalWorkflowService {

    /**
     * Service lines waiting for or in the hands of the department. {@code type} limits it to laboratory or imaging
     * (all when null); {@code status} to one status (waiting and in progress when null, so finished work leaves the
     * list).
     */
    Page<WorklistItemResponse> worklist(ParaclinicalServiceType type, ParaclinicalStatus status, Pageable pageable);

    /**
     * Service lines handled by the signed-in technician (most recently completed/started first).
     * When {@code status} is null, returns both {@code PROCESSING} and {@code COMPLETED} lines handled by the caller.
     */
    Page<WorklistItemResponse> myWorklist(ParaclinicalServiceType type, ParaclinicalStatus status,
                                          String actorUserId, Pageable pageable);

    /**
     * Read-only view of one paraclinical service line (including completed results and attachments) for a technician.
     */
    ParaclinicalDetailUpdateResponse getDetail(String detailId, String actorUserId);

    /**
     * A technician takes a waiting service line (TiepNhan): it becomes in progress with the technician and the start
     * time recorded, and the status of its order is recalculated. Anyone who is not a technician is refused.
     *
     * <p><b>Safe to retry.</b> The technician who already took the line gets the same answer again, marked as a
     * replay; a line taken by another technician is refused with 409.
     */
    Idempotent<ParaclinicalDetailUpdateResponse> accept(String detailId, String actorUserId);

    /**
     * Saves the result of a line in progress and completes it ({@code CapNhatKetQua}). When it was the last open
     * line the order is complete too, and the ordering doctor is notified once the transaction has committed. The
     * encounter stays in "awaiting results" until that doctor confirms reading them. Only the technician who took the line may
     * save it; a doctor is refused with the specific message.
     *
     * <p><b>Safe to retry.</b> Saving the same texts again for a line this technician already completed answers with
     * the saved result, marked as a replay, and does not close the order or notify anyone a second time. Different
     * texts for a completed line are refused with 409: a saved result is never overwritten.
     */
    Idempotent<ParaclinicalDetailUpdateResponse> saveResult(String detailId, SaveResultRequest request, String actorUserId);
}
