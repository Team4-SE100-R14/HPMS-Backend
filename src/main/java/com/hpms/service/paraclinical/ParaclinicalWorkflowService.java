package com.hpms.service.paraclinical;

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
     * A technician takes a waiting service line (TiepNhan): it becomes in progress with the technician and the start
     * time recorded, and the status of its order is recalculated. Anyone who is not a technician is refused.
     */
    ParaclinicalDetailUpdateResponse accept(String detailId, String actorUserId);

    /**
     * Saves the result of a line in progress and completes it ({@code CapNhatKetQua}). When it was the last open
     * line the order is complete too: the encounter goes back to "in progress" so the doctor can sign it off, and
     * the ordering doctor is notified once the transaction has committed. Only the technician who took the line may
     * save it; a doctor is refused with the specific message.
     */
    ParaclinicalDetailUpdateResponse saveResult(String detailId, SaveResultRequest request, String actorUserId);
}
