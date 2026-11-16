package com.hpms.service.encounter.impl;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.encounter.CodeRedReminderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the reminder at a fixed delay: the next run starts a set time after the previous one ends, so a slow run never
 * overlaps itself. It is safe on several nodes, because a visit is marked as reminded by the statement that picks it.
 */
@Component
@ConditionalOnProperty(name = PropertyKeys.CODE_RED_REMINDER_ENABLED, havingValue = "true", matchIfMissing = true)
public class CodeRedReminderJob {

    private static final Logger log = LoggerFactory.getLogger(CodeRedReminderJob.class);

    private final CodeRedReminderService reminderService;

    public CodeRedReminderJob(CodeRedReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @Scheduled(fixedDelayString = PropertyKeys.CODE_RED_CHECK_INTERVAL,
            initialDelayString = PropertyKeys.CODE_RED_CHECK_INTERVAL)
    void run() {
        try {
            reminderService.remindDueSoon();
        } catch (RuntimeException e) {
            // the next run tries again
            log.error("The reminder about Code Red identities failed: {}", e.toString());
        }
    }
}
