package com.hpms.service.security.pii;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Runs {@link PiiBackfillService} once at startup when {@code PII_BACKFILL_ON_STARTUP=true}. Meant for
 * the first start after loading seed data or upgrading a database that holds plaintext PII; safe to
 * leave on, and never allowed to abort application startup if a legacy row violates a constraint.
 */
@Component
@ConditionalOnProperty(name = "app.security.pii.backfill-on-startup", havingValue = "true")
public class PiiBackfillRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PiiBackfillRunner.class);

    private final PiiBackfillService backfillService;

    public PiiBackfillRunner(PiiBackfillService backfillService) {
        this.backfillService = backfillService;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            backfillService.run();
        } catch (RuntimeException e) {
            log.error("Startup PII backfill encountered an unexpected error; continuing application startup", e);
        }
    }
}
