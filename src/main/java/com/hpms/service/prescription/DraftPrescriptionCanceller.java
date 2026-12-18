package com.hpms.service.prescription;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.entity.prescription.Prescription;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/** Cancels the draft of a visit that is about to be locked: it can no longer be finished after that. */
@Component
public class DraftPrescriptionCanceller {

    private final PrescriptionRepository prescriptionRepository;
    private final AccountAuditRecorder audit;

    public DraftPrescriptionCanceller(PrescriptionRepository prescriptionRepository, AccountAuditRecorder audit) {
        this.prescriptionRepository = prescriptionRepository;
        this.audit = audit;
    }

    /**
     * Cancels the draft of the visit, if any. The caller holds the row of the visit locked.
     *
     * @param actorUserId who closes the visit; {@code null} when the system does
     */
    public void cancelDraftOf(String encounterId, String actorUserId, String reason, Instant at) {
        Optional<Prescription> draft = prescriptionRepository.findByEncounter_EncounterIdAndStatus(encounterId,
                ClinicalConstants.PRESCRIPTION_DRAFT);
        if (draft.isEmpty()) {
            return;
        }
        Prescription prescription = draft.get();
        prescription.setStatus(ClinicalConstants.PRESCRIPTION_CANCELLED);
        prescription.setUpdatedAt(at);
        AuditJson detail = AuditJson.object();
        if (actorUserId == null) {
            detail.put("actor", AuditConstants.SYSTEM_ACTOR);
        }
        audit.record(actorUserId, AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_PRESCRIPTION,
                prescription.getPrescriptionId(), detail
                        .put("reason", reason)
                        .put("encounterId", encounterId)
                        .change("status", ClinicalConstants.PRESCRIPTION_DRAFT,
                                ClinicalConstants.PRESCRIPTION_CANCELLED)
                        .build());
    }
}
