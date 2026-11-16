package com.hpms.service.encounter.impl;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.enums.EncounterStatus;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.encounter.EncounterAutoLockService;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

@Service
public class EncounterAutoLockServiceImpl implements EncounterAutoLockService {

    private static final Logger log = LoggerFactory.getLogger(EncounterAutoLockServiceImpl.class);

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
    public int lockExpired() {
        int total = 0;
        for (int batch = 1; batch <= EncounterConstants.AUTO_LOCK_MAX_BATCHES; batch++) {
            Integer locked = transaction.execute(status -> lockBatch());
            total += locked == null ? 0 : locked;
            if (locked == null || locked < EncounterConstants.AUTO_LOCK_BATCH_SIZE) {
                return total;
            }
        }
        log.warn("Automatic lock stopped after {} batches; the rest is taken on the next run",
                EncounterConstants.AUTO_LOCK_MAX_BATCHES);
        return total;
    }

    /** One transaction: the visits are locked for update, closed, their drafts cancelled and every lock audited. */
    private int lockBatch() {
        Instant now = clock.instant();
        List<ClinicalEncounter> expired = encounterRepository.findExpiredForLock(
                EncounterStatus.COMPLETED.name(), now.minus(EncounterConstants.AUTO_LOCK_AFTER),
                PageRequest.of(0, EncounterConstants.AUTO_LOCK_BATCH_SIZE));
        if (expired.isEmpty()) {
            return 0;
        }

        for (ClinicalEncounter encounter : expired) {
            String previousStatus = encounter.getStatus();
            encounter.setStatus(EncounterStatus.COMPLETED.name());
            encounter.setIsLocked(true);
            encounter.setLockedAt(now);
            encounter.setCompletionTime(now);
            encounter.setClosureNote(EncounterConstants.AUTO_LOCK_NOTE);
            audit.record(null, AuditConstants.ACTION_AUTO_LOCK, AuditConstants.ENTITY_ENCOUNTER,
                    encounter.getEncounterId(),
                    AuditJson.object()
                            .put("reason", EncounterConstants.AUTO_LOCK_NOTE)
                            .put("previousStatus", previousStatus)
                            .build());
        }
        int cancelled = prescriptionRepository.cancelDrafts(
                expired.stream().map(ClinicalEncounter::getEncounterId).toList(),
                EncounterConstants.PRESCRIPTION_DRAFT, EncounterConstants.PRESCRIPTION_CANCELLED, now);
        log.info("Locked {} visit(s) unsigned for more than {}; cancelled {} prescription draft(s)", expired.size(),
                EncounterConstants.AUTO_LOCK_AFTER, cancelled);
        return expired.size();
    }
}
