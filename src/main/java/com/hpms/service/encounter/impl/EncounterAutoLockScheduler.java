package com.hpms.service.encounter.impl;

import com.hpms.service.encounter.EncounterAutoLockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the auto-lock of overdue visits at a fixed pace; one run starts only after the previous one has ended. */
@Slf4j
@Component
@RequiredArgsConstructor
public class EncounterAutoLockScheduler {

    private final EncounterAutoLockService autoLockService;

    /** Locks what is overdue and reports how many visits that was. */
    @Scheduled(initialDelayString = "${app.encounter.auto-lock.initial-delay}",
            fixedDelayString = "${app.encounter.auto-lock.interval}")
    public void lockOverdueEncounters() {
        int lockedCount = autoLockService.lockOverdueEncounters();
        if (lockedCount > 0) {
            log.info("Auto-locked {} encounters left open for more than 24 hours", lockedCount);
        }
    }
}
