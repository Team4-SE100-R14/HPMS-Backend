package com.hpms.service.encounter.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.encounter.EncounterAutoLockService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the automatic lock of unsigned visits on a schedule. Every application node may run it: the service skips rows
 * another node holds, so a visit is never handled twice. It never throws, so a failed run does not stop the schedule.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.ENCOUNTER_AUTO_LOCK_ENABLED, havingValue = "true", matchIfMissing = true)
public class EncounterAutoLockJob {

    private static final Logger log = LoggerFactory.getLogger(EncounterAutoLockJob.class);

    private final EncounterAutoLockService autoLockService;

    public EncounterAutoLockJob(EncounterAutoLockService autoLockService) {
        this.autoLockService = autoLockService;
    }

    @Scheduled(fixedDelayString = PropertyKeys.ENCOUNTER_AUTO_LOCK_INTERVAL,
            initialDelayString = PropertyKeys.ENCOUNTER_AUTO_LOCK_INTERVAL)
    public void run() {
        try {
            autoLockService.lockExpired();
        } catch (RuntimeException e) {
            log.error("Automatic lock of unsigned visits failed; it is tried again on the next run: {}", e.toString());
        }
    }
}
