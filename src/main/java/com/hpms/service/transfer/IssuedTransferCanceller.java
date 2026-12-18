package com.hpms.service.transfer;

import com.hpms.constant.AuditConstants;
import com.hpms.constant.TransferConstants;
import com.hpms.enums.HospitalTransferStatus;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.util.AuditJson;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Cancels the form in effect of a visit the 24-hour job locks, so that no form stands for a closed visit. */
@Component
public class IssuedTransferCanceller {

    private final HospitalTransferRepository transferRepository;
    private final AccountAuditRecorder audit;

    public IssuedTransferCanceller(HospitalTransferRepository transferRepository, AccountAuditRecorder audit) {
        this.transferRepository = transferRepository;
        this.audit = audit;
    }

    /** Cancels the form of the visit, if one is in effect. The caller holds the row of the visit locked. */
    public void cancelForAutoLockedEncounter(String encounterId, Instant at) {
        transferRepository.findByEncounterIdAndStatus(encounterId, HospitalTransferStatus.ISSUED.name())
                .ifPresent(transfer -> {
                    transfer.setStatus(HospitalTransferStatus.CANCELLED.name());
                    transfer.setCancelReason(TransferConstants.AUTO_LOCK_CANCEL_REASON);
                    transfer.setCancelledAt(at);
                    audit.record(null, AuditConstants.ACTION_CANCEL, AuditConstants.ENTITY_HOSPITAL_TRANSFER,
                            transfer.getTransferId(), AuditJson.object()
                                    .put("actor", AuditConstants.SYSTEM_ACTOR)
                                    .put("encounterId", encounterId)
                                    .change("status", HospitalTransferStatus.ISSUED.name(),
                                            HospitalTransferStatus.CANCELLED.name())
                                    .build());
                });
    }
}
