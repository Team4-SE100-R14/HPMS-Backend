package com.hpms.service;

import com.hpms.repository.CodeSequenceRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Hands out identifiers of the form {@code PREFIX-YY-xxxx} (e.g. {@code NV-26-0001}): YY is the last two
 * digits of the current year, xxxx a counter that restarts every year, zero-padded to four digits and
 * simply growing wider past 9999.
 *
 * <p>Incrementing the counter row locks it until the caller's transaction ends, so concurrent callers
 * receive different, consecutive numbers, and a number taken by a transaction that rolls back is given
 * out again (no gaps).
 */
@Service
public class CodeGenerator {

    /** The hospital's calendar decides when the year changes, not UTC. */
    static final ZoneId HOSPITAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final CodeSequenceRepository repository;
    private final TransactionTemplate newTransaction;
    private final Clock clock;

    public CodeGenerator(CodeSequenceRepository repository, PlatformTransactionManager transactionManager,
                         Clock clock) {
        this.repository = repository;
        this.newTransaction = new TransactionTemplate(transactionManager);
        this.newTransaction.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock;
    }

    /**
     * Takes the next code for the prefix. Must be called inside the transaction that stores the entity
     * the code identifies, so the number and the entity commit or roll back together.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(String prefix) {
        int year = clock.instant().atZone(HOSPITAL_ZONE).getYear() % 100;
        String key = "%s-%02d".formatted(prefix, year);
        ensureRowExists(key);

        repository.increment(key);
        return "%s-%04d".formatted(key, repository.currentValue(key));
    }

    /**
     * Creates the year's counter in its own transaction. Two requests may both try on the first use of a
     * year; the loser's insert fails, which is fine because the row then exists. Done separately because a
     * failed insert would otherwise poison the caller's transaction. (It needs a second connection while the
     * caller holds one, which only matters if as many requests as the pool has connections hit the very first
     * use of a year at the same moment.)
     */
    private void ensureRowExists(String key) {
        if (repository.existsById(key)) {
            return;
        }
        try {
            newTransaction.executeWithoutResult(status -> repository.createIfAbsent(key));
        } catch (DataIntegrityViolationException alreadyCreatedByAnotherRequest) {
            // the row exists now, which is all that was needed
        }
    }
}
