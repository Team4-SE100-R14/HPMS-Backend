package com.hpms.service.security.pii;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Runs {@link PiiBackfillService} once at startup when {@code PII_BACKFILL_ON_STARTUP=true}. Meant for
 * the first start after loading seed data or upgrading a database that holds plaintext PII; safe to
 * leave on, but unnecessary afterwards.
 */
@Component
@ConditionalOnProperty(name = "app.security.pii.backfill-on-startup", havingValue = "true")
public class PiiBackfillRunner implements ApplicationRunner {

    private final PiiBackfillService backfillService;

    public PiiBackfillRunner(PiiBackfillService backfillService) {
        this.backfillService = backfillService;
    }

    @Override
    public void run(ApplicationArguments args) {
        backfillService.run();
    }
}
