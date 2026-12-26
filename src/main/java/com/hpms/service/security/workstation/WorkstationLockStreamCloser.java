package com.hpms.service.security.workstation;

import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.monitoring.AlertStreamHub;
import com.hpms.service.paraclinical.ParaclinicalEventStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Closes the live streams of a session once its workstation lock is committed, so a locked screen stops receiving
 * patient data. A new stream cannot be opened while locked: the lock filter refuses the request.
 */
@Component
public class WorkstationLockStreamCloser {

    private final AlertStreamHub alertStreams;
    private final EncounterQueueStream queueStreams;
    private final ParaclinicalEventStream paraclinicalStreams;

    /** Creates the closer over all three SSE hubs (alerts, reception queue, and paraclinical results). */
    @Autowired
    public WorkstationLockStreamCloser(AlertStreamHub alertStreams, EncounterQueueStream queueStreams,
                                       ParaclinicalEventStream paraclinicalStreams) {
        this.alertStreams = alertStreams;
        this.queueStreams = queueStreams;
        this.paraclinicalStreams = paraclinicalStreams;
    }

    /** Ends every live SSE stream of every session of the locked workstation. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void closeStreamsOfLockedWorkstation(WorkstationLockedEvent event) {
        event.sessionIds().forEach(sessionId -> {
            alertStreams.closeSession(sessionId);
            queueStreams.closeSessionStreams(sessionId);
            if (paraclinicalStreams != null) {
                paraclinicalStreams.closeSession(sessionId);
            }
        });
    }
}
