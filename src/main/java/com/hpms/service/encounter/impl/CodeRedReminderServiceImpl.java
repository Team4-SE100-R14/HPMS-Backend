package com.hpms.service.encounter.impl;

import com.hpms.config.CodeRedProperties;
import com.hpms.dto.response.encounter.IdentityDueResponse;
import com.hpms.repository.consultation.CodeRedReminderRepository;
import com.hpms.repository.consultation.CodeRedReminderRepository.DueIdentity;
import com.hpms.service.encounter.CodeRedReminderService;
import com.hpms.service.encounter.EncounterQueueNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * The visits are marked in a transaction opened here and the screens are told after it commits, so a message never
 * announces a visit whose mark was rolled back, and a failed message never undoes a mark.
 */
@Service
public class CodeRedReminderServiceImpl implements CodeRedReminderService {

    private static final Logger log = LoggerFactory.getLogger(CodeRedReminderServiceImpl.class);

    private final CodeRedReminderRepository reminders;
    private final EncounterQueueNotifier notifier;
    private final CodeRedProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public CodeRedReminderServiceImpl(CodeRedReminderRepository reminders,
                                      EncounterQueueNotifier notifier,
                                      CodeRedProperties properties,
                                      Clock clock,
                                      PlatformTransactionManager transactionManager) {
        this.reminders = reminders;
        this.notifier = notifier;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public int remindDueSoon() {
        Instant now = clock.instant();
        // a visit that began this long ago or earlier is due within "reminderBefore", or already overdue
        Instant startedBefore = now.minus(properties.identityTtl().minus(properties.reminderBefore()));
        List<DueIdentity> due = transaction.execute(status -> reminders.claimDue(startedBefore, now));
        if (due == null || due.isEmpty()) {
            return 0;
        }

        for (DueIdentity visit : due) {
            Instant dueAt = visit.startedAt().plus(properties.identityTtl());
            long minutesLeft = Math.max(0, Duration.between(now, dueAt).toMinutes());
            try {
                notifier.identityDue(new IdentityDueResponse(visit.encounterId(), visit.patientId(),
                        visit.temporaryName(), dueAt, minutesLeft));
            } catch (RuntimeException e) {
                log.warn("The front desk could not be reminded about Code Red visit {}: {}", visit.encounterId(),
                        e.getMessage());
            }
        }
        log.info("{} Code Red visit(s) reminded that the identity is about to be due", due.size());
        return due.size();
    }
}
