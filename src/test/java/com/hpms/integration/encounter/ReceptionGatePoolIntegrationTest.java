package com.hpms.integration.encounter;

import com.hpms.service.encounter.ReceptionGate;
import com.hpms.support.TestContainers;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The connection pool against a real PostgreSQL, without the application around it. A reception keeps the connection
 * of its transaction and, inside it, the code generator opens a transaction of its own, which takes a second one. The
 * first test shows what that does to a small pool with no limit; the second shows that the gate, which lets only half
 * the pool in, serves the same load.
 */
class ReceptionGatePoolIntegrationTest {

    private static final int POOL_SIZE = 4;

    private HikariDataSource pool;

    private HikariDataSource pool(long connectionTimeoutMillis) {
        var postgres = TestContainers.postgres();
        pool = new HikariDataSource();
        pool.setJdbcUrl(postgres.getJdbcUrl());
        pool.setUsername(postgres.getUsername());
        pool.setPassword(postgres.getPassword());
        pool.setMaximumPoolSize(POOL_SIZE);
        pool.setConnectionTimeout(connectionTimeoutMillis);
        return pool;
    }

    @AfterEach
    void closePool() {
        if (pool != null) {
            pool.close();
        }
    }

    /** What a reception does with the pool: its own transaction, and inside it one more of its own, like the generator. */
    private static void reception(HikariDataSource source, long holdMillis) {
        var transactions = new DataSourceTransactionManager(source);
        var outer = new TransactionTemplate(transactions);
        var inner = new TransactionTemplate(transactions);
        inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var jdbc = new JdbcTemplate(source);
        outer.executeWithoutResult(status -> {
            jdbc.queryForObject("SELECT 1", Integer.class);
            try {
                Thread.sleep(holdMillis);   // long enough for the others to take their connections too
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            inner.executeWithoutResult(innerStatus -> jdbc.queryForObject("SELECT 1", Integer.class));
        });
    }

    private static List<Future<Void>> startTogether(ExecutorService threads, int receptions, Runnable reception)
            throws InterruptedException {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> results = new ArrayList<>();
        for (int i = 0; i < receptions; i++) {
            results.add(threads.submit(() -> {
                start.await();
                reception.run();
                return null;
            }));
        }
        start.countDown();
        return results;
    }

    @Test
    @DisplayName("With no limit, as many receptions as the pool has connections each hold one and wait for a second: "
            + "none is given, and they fail when the pool's wait is over")
    void withoutTheGateThePoolIsExhausted() throws Exception {
        HikariDataSource source = pool(1_000);
        ExecutorService threads = Executors.newFixedThreadPool(POOL_SIZE);
        try {
            List<Future<Void>> results = startTogether(threads, POOL_SIZE, () -> reception(source, 400));

            int exhausted = 0;
            for (Future<Void> result : results) {
                try {
                    result.get(30, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof CannotCreateTransactionException) {
                        exhausted++;
                    }
                }
            }

            assertThat(exhausted).as("receptions that could not get their second connection").isGreaterThan(0);
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    @DisplayName("With the gate, which lets half the pool in, twice as many receptions as the pool has connections "
            + "are all served, one wave after another")
    void withTheGateEveryReceptionIsServed() throws Exception {
        HikariDataSource source = pool(10_000);
        ReceptionGate gate = new ReceptionGate(source);
        assertThat(gate.capacity()).isEqualTo(POOL_SIZE / 2);
        int receptions = POOL_SIZE * 2;
        ExecutorService threads = Executors.newFixedThreadPool(receptions);
        try {
            List<Future<Void>> results = startTogether(threads, receptions,
                    () -> gate.enter(() -> {
                        reception(source, 200);
                        return null;
                    }));

            for (Future<Void> result : results) {
                result.get(60, TimeUnit.SECONDS);   // none of them fails
            }
            assertThat(results).allSatisfy(result -> assertThat(result.isDone()).isTrue());
        } finally {
            threads.shutdownNow();
        }
    }
}
