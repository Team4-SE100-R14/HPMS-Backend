package com.hpms.service.security.workstation;

import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.monitoring.AlertStreamHub;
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

    /** Creates the closer over the stream hubs that know the session of each connection. */
    public WorkstationLockStreamCloser(AlertStreamHub alertStreams, EncounterQueueStream queueStreams) {
        this.alertStreams = alertStreams;
        this.queueStreams = queueStreams;
    }

    /** Ends the alert and reception-queue streams of every session of the locked workstation. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void closeStreamsOfLockedWorkstation(WorkstationLockedEvent event) {
        event.sessionIds().forEach(sessionId -> {
            alertStreams.closeSession(sessionId);
            queueStreams.closeSessionStreams(sessionId);
        });
    }
}
