package com.hpms.service.inpatient;

import com.hpms.constant.InpatientConstants;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.inpatient.Bed;
import com.hpms.entity.inpatient.BedStatusHistory;
import com.hpms.enums.BedStatus;
import com.hpms.repository.inpatient.BedStatusHistoryRepository;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/** Changes the status of a bed and writes the line of its history in the same step, so no change goes unrecorded. */
@Component
public class BedStatusChanger {

    private final BedStatusHistoryRepository historyRepository;

    public BedStatusChanger(BedStatusHistoryRepository historyRepository) {
        this.historyRepository = historyRepository;
    }

    /**
     * Gives the bed its new status and records who changed it, when and why. The bed must be a managed entity that
     * the caller holds locked, and the change must follow {@link BedStatus#canTransitionTo(BedStatus)}.
     */
    public void change(Bed bed, BedStatus newStatus, Instant at, MedicalStaff changedBy, String reason) {
        String previousStatus = bed.getBedStatus();
        BedStatus current = BedStatus.valueOf(previousStatus);
        if (!current.canTransitionTo(newStatus)) {
            throw new IllegalStateException("Invalid bed status transition from " + current
                    + " to " + newStatus + " for bed " + bed.getBedId());
        }
        bed.setBedStatus(newStatus.name());
        bed.setUpdatedAt(at);
        historyRepository.save(BedStatusHistory.builder()
                .bedStatusHistoryId(InpatientConstants.BED_STATUS_HISTORY_ID_PREFIX + UUID.randomUUID())
                .bed(bed)
                .oldStatus(previousStatus)
                .newStatus(newStatus.name())
                .changedAt(at)
                .changedByUser(changedBy)
                .reason(reason)
                .build());
    }
}
