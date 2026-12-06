package com.hpms.service.analytics;

import java.time.Duration;

/** The 15-minute facility cooldown of the manual monthly AI report trigger (UC-REPORT-07). */
public interface AiReportCooldownStore {

    /**
     * Creates the cooldown of the evaluation month if it does not exist yet.
     *
     * @return {@code true} when this caller acquired it and may run the workflow; {@code false} while a previous run
     * is still cooling down
     */
    boolean acquire(String reportMonth, Duration cooldownDuration);
}
