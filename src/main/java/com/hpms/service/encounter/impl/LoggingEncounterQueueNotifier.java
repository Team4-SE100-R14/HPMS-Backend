package com.hpms.service.encounter.impl;

import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.EncounterQueuedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stand-in until the real-time stream is connected: records that a patient joined a queue and nothing more. */
@Component
public class LoggingEncounterQueueNotifier implements EncounterQueueNotifier {

    private static final Logger log = LoggerFactory.getLogger(LoggingEncounterQueueNotifier.class);

    @Override
    public void queued(EncounterQueuedEvent event) {
        log.info("Encounter {} queued in department {} as number {}", event.encounterId(), event.departmentCode(),
                event.queueNumber());
    }
}
