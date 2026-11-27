package com.hpms.service.encounter;

import com.hpms.constant.EncounterConstants;
import com.hpms.exception.AppException;
import com.hpms.exception.EncounterErrorCode;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Lets only as many receptions run at once as the connection pool can serve. A reception holds the connection of its
 * transaction and, inside it, the code generator opens a second one, so each needs two at its peak. With no limit,
 * enough receptions at once each hold a connection and wait for a second one that nobody gives back: the pool is
 * exhausted and the requests fail after the pool's own timeout. Here a reception waits for its turn holding nothing,
 * and goes in when a running one is done; if its turn does not come in time, the receptionist is told the system is
 * busy.
 */
@Component
public class ReceptionGate {

    private static final Logger log = LoggerFactory.getLogger(ReceptionGate.class);

    private final int capacity;
    private final Semaphore turns;
    private final Duration maxWait;

    @Autowired
    public ReceptionGate(DataSource dataSource) {
        this(capacityFor(dataSource), EncounterConstants.RECEPTION_MAX_WAIT);
    }

    public ReceptionGate(int capacity, Duration maxWait) {
        this.capacity = Math.max(1, capacity);
        // fair, so the receptions that waited longest go in first
        this.turns = new Semaphore(this.capacity, true);
        this.maxWait = maxWait;
    }

    /** How many receptions may run at the same time. */
    public int capacity() {
        return capacity;
    }

    /**
     * Runs the reception once its turn comes, and gives the turn back when it is done, however it ends.
     *
     * @throws AppException {@code ENC_004} when the turn did not come within the longest wait, or the wait was
     *         interrupted
     */
    public <T> T enter(Supplier<T> reception) {
        boolean admitted;
        try {
            admitted = turns.tryAcquire(maxWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AppException(EncounterErrorCode.QUEUE_BUSY, e);
        }
        if (!admitted) {
            log.warn("A reception waited {} ms for its turn and gave up; {} may run at once", maxWait.toMillis(),
                    capacity);
            throw new AppException(EncounterErrorCode.QUEUE_BUSY);
        }
        try {
            return reception.get();
        } finally {
            turns.release();
        }
    }

    /** Half the pool, since a reception needs two connections at its peak; the pool's default size if it is unknown. */
    static int capacityFor(DataSource dataSource) {
        int poolSize = EncounterConstants.DEFAULT_POOL_SIZE;
        try {
            if (dataSource instanceof HikariDataSource hikari) {
                poolSize = hikari.getMaximumPoolSize();
            } else if (dataSource.isWrapperFor(HikariDataSource.class)) {
                poolSize = dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize();
            }
        } catch (SQLException e) {
            log.warn("The size of the connection pool could not be read, so {} is assumed", poolSize);
        }
        return Math.max(1, poolSize / EncounterConstants.CONNECTIONS_PER_RECEPTION);
    }
}
