package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.prescription.Prescription;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.encounter.EncounterAutoLockService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Locks overdue visits one by one, each in its own transaction, so that a visit that cannot be locked undoes nothing
 * but itself. The row of the visit is taken first, as everywhere else, and its state is read again under that lock:
 * a doctor who signs off at the same moment wins, and several servers may run the job at once.
 */
@Slf4j
@Service
public class EncounterAutoLockServiceImpl implements EncounterAutoLockService {

    private final ClinicalEncounterRepository encounterRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public EncounterAutoLockServiceImpl(ClinicalEncounterRepository encounterRepository,
                                        PrescriptionRepository prescriptionRepository,
                                        AccountAuditRecorder audit,
                                        Clock clock,
                                        PlatformTransactionManager transactionManager) {
        this.encounterRepository = encounterRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.audit = audit;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public int lockOverdueEncounters() {
        Instant receivedUntil = clock.instant().minus(ClinicalConstants.AUTO_LOCK_AFTER);
        int lockedCount = 0;
        String lastEncounterId = "";
        List<String> batch;
        do {
            // read in the order of the codes, so that a visit that could not be locked is passed by, not read again
            batch = encounterRepository.findOverdueEncounterIds(EncounterStatus.openStatusNames(), receivedUntil,
                    lastEncounterId, Limit.of(ClinicalConstants.AUTO_LOCK_BATCH_SIZE));
            for (String encounterId : batch) {
                if (lockSafely(encounterId)) {
                    lockedCount++;
                }
                lastEncounterId = encounterId;
            }
        } while (batch.size() == ClinicalConstants.AUTO_LOCK_BATCH_SIZE);
        return lockedCount;
    }

    /** Locks one visit; a failure is logged and left for the next run. */
    private boolean lockSafely(String encounterId) {
        try {
            return Boolean.TRUE.equals(transaction.execute(status -> lockInTransaction(encounterId)));
        } catch (RuntimeException failure) {
            log.warn("Encounter {} could not be auto-locked and will be tried again at the next run", encounterId,
                    failure);
            return false;
        }
    }

    /** @return {@code false} when another transaction holds the visit or it was closed in the meantime */
    private boolean lockInTransaction(String encounterId) {
        Optional<ClinicalEncounter> available = encounterRepository.findByIdForUpdateSkipLocked(encounterId);
        if (available.isEmpty() || !EncounterStatus.openStatusNames().contains(available.get().getStatus())) {
            return false;
        }
        ClinicalEncounter encounter = available.get();
        Instant now = clock.instant();
        cancelDraftPrescription(encounterId, now);

        String previousStatus = encounter.getStatus();
        encounter.setStatus(EncounterStatus.COMPLETED.name());
        encounter.setIsLocked(true);
        encounter.setCompletionTime(now);
        encounter.setLockedAt(now);
        encounter.setClosureNote(ClinicalConstants.AUTO_LOCK_NOTE);
        audit.record(null, AuditConstants.ACTION_AUTO_LOCK, AuditConstants.ENTITY_ENCOUNTER, encounterId,
                AuditJson.object()
                        .put("actor", AuditConstants.SYSTEM_ACTOR)
                        .put("reason", ClinicalConstants.AUTO_LOCK_NOTE)
                        .change("status", previousStatus, EncounterStatus.COMPLETED.name())
                        .change("locked", "false", "true")
                        .build());
        return true;
    }

    /** Cancels the draft of the visit, if any: it can no longer be finished once the visit is locked. */
    private void cancelDraftPrescription(String encounterId, Instant now) {
        Optional<Prescription> draft = prescriptionRepository.findByEncounter_EncounterIdAndStatus(encounterId,
                ClinicalConstants.PRESCRIPTION_DRAFT);
        if (draft.isEmpty()) {
            return;
        }
        Prescription prescription = draft.get();
        prescription.setStatus(ClinicalConstants.PRESCRIPTION_CANCELLED);
        prescription.setUpdatedAt(now);
        audit.record(null, AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_PRESCRIPTION,
                prescription.getPrescriptionId(),
                AuditJson.object()
                        .put("actor", AuditConstants.SYSTEM_ACTOR)
                        .put("reason", ClinicalConstants.AUTO_LOCK_NOTE)
                        .put("encounterId", encounterId)
                        .change("status", ClinicalConstants.PRESCRIPTION_DRAFT,
                                ClinicalConstants.PRESCRIPTION_CANCELLED)
                        .build());
    }
}
