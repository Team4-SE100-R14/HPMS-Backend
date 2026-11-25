package com.hpms.service.encounter;

import com.hpms.exception.AppException;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ReceptionGateTest {

    private static AppException busy(Throwable thrown) {
        assertThat(thrown).isInstanceOf(AppException.class);
        AppException refusal = (AppException) thrown;
        assertThat(refusal.getCode()).isEqualTo("ENC_004");
        return refusal;
    }

    // ---------------- how many may run at once ----------------

    @Test
    @DisplayName("Half the pool may run at once, since a reception needs two connections at its peak")
    void capacityIsHalfThePool() {
        for (int[] sizes : new int[][]{{10, 5}, {20, 10}, {11, 5}, {4, 2}}) {
            HikariDataSource pool = new HikariDataSource();
            pool.setMaximumPoolSize(sizes[0]);

            assertThat(new ReceptionGate(pool).capacity()).as("pool of %d", sizes[0]).isEqualTo(sizes[1]);
        }
    }

    @Test
    @DisplayName("A tiny pool still lets one reception run, and a data source that is not a Hikari pool "
            + "is taken as the default size")
    void capacityHasAFloorAndADefault() {
        HikariDataSource tiny = new HikariDataSource();
        tiny.setMaximumPoolSize(1);

        assertThat(new ReceptionGate(tiny).capacity()).isEqualTo(1);
        assertThat(new ReceptionGate(mock(DataSource.class)).capacity()).isEqualTo(5);
        assertThat(new ReceptionGate(0, Duration.ofSeconds(1)).capacity()).isEqualTo(1);
    }

    // ---------------- the limit holds ----------------

    @Test
    @DisplayName("No more receptions than the capacity run at the same moment, and every one of them is served")
    void neverMoreThanTheCapacityAtOnce() throws Exception {
        int receptions = 12;
        ReceptionGate gate = new ReceptionGate(5, Duration.ofSeconds(10));
        AtomicInteger running = new AtomicInteger();
        AtomicInteger mostAtOnce = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(receptions);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < receptions; i++) {
                int number = i;
                results.add(pool.submit(() -> {
                    start.await();
                    return gate.enter(() -> {
                        int now = running.incrementAndGet();
                        mostAtOnce.accumulateAndGet(now, Math::max);
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                        running.decrementAndGet();
                        return number;
                    });
                }));
            }
            start.countDown();

            List<Integer> served = new ArrayList<>();
            for (Future<Integer> result : results) {
                served.add(result.get(20, TimeUnit.SECONDS));
            }

            assertThat(served).hasSize(receptions).doesNotHaveDuplicates();
            assertThat(mostAtOnce.get()).isLessThanOrEqualTo(5);
            assertThat(mostAtOnce.get()).as("the capacity is used, not just one at a time").isGreaterThan(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // ---------------- the turn comes back ----------------

    @Test
    @DisplayName("The turn is given back when a reception ends with an error, so the next one is not held up")
    void turnIsGivenBackAfterAnError() {
        ReceptionGate gate = new ReceptionGate(1, Duration.ofMillis(200));

        assertThatThrownBy(() -> gate.enter(() -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(gate.enter(() -> "served")).isEqualTo("served");
    }

    @Test
    @DisplayName("A reception that waits longer than the longest wait is told the system is busy, "
            + "and the next one goes in once the running one is done")
    void givesUpWhenTheTurnDoesNotCome() throws Exception {
        ReceptionGate gate = new ReceptionGate(1, Duration.ofMillis(100));
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<String> running = pool.submit(() -> gate.enter(() -> {
                inside.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "first";
            }));
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

            assertThatThrownBy(() -> gate.enter(() -> "second")).satisfies(thrown -> busy(thrown));

            release.countDown();
            assertThat(running.get(5, TimeUnit.SECONDS)).isEqualTo("first");
            assertThat(gate.enter(() -> "third")).isEqualTo("third");
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("A wait that is interrupted ends as the system being busy, and the thread stays interrupted")
    void interruptedWait() throws Exception {
        ReceptionGate gate = new ReceptionGate(1, Duration.ofSeconds(30));
        CountDownLatch inside = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService holder = Executors.newSingleThreadExecutor();
        ExecutorService waiter = Executors.newSingleThreadExecutor();
        try {
            holder.submit(() -> gate.enter(() -> {
                inside.countDown();
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }));
            assertThat(inside.await(5, TimeUnit.SECONDS)).isTrue();

            AtomicInteger stayedInterrupted = new AtomicInteger();
            Future<Throwable> outcome = waiter.submit(() -> {
                Thread.currentThread().interrupt();
                try {
                    gate.enter(() -> "never");
                    return null;
                } catch (Throwable thrown) {
                    if (Thread.currentThread().isInterrupted()) {
                        stayedInterrupted.incrementAndGet();
                    }
                    return thrown;
                }
            });

            busy(outcome.get(5, TimeUnit.SECONDS));
            assertThat(stayedInterrupted.get()).isEqualTo(1);
        } finally {
            release.countDown();
            holder.shutdownNow();
            waiter.shutdownNow();
        }
    }
}
