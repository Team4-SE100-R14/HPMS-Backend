package com.hpms.service.inpatient;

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
     * the caller holds locked, so the status it had is the one the history gets.
     */
    public void change(Bed bed, BedStatus newStatus, Instant at, MedicalStaff changedBy, String reason) {
        String previousStatus = bed.getBedStatus();
        bed.setBedStatus(newStatus.name());
        bed.setUpdatedAt(at);
        historyRepository.save(BedStatusHistory.builder()
                .bedStatusHistoryId("bsh_" + UUID.randomUUID())
                .bed(bed)
                .oldStatus(previousStatus)
                .newStatus(newStatus.name())
                .changedAt(at)
                .changedByUser(changedBy)
                .reason(reason)
                .build());
    }
}
