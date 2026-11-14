package com.hpms.integration.account;

import com.hpms.integration.AbstractIntegrationTest;
import com.hpms.service.account.CodeGenerator;
import com.hpms.constant.AccountConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The counter against a real database and real transactions (H2 in the default run, PostgreSQL when the
 * datasource is overridden).
 */
class CodeGeneratorConcurrencyTest extends AbstractIntegrationTest {

    @Autowired private CodeGenerator generator;
    @Autowired private com.hpms.repository.auth.CodeSequenceRepository sequences;
    @Autowired private PlatformTransactionManager transactionManager;

    /** A prefix no other test uses, so the counter starts at zero. */
    private static String freshPrefix() {
        return "T" + UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase();
    }

    private String take(String prefix) {
        return new TransactionTemplate(transactionManager).execute(status -> generator.next(prefix));
    }

    @Test
    @DisplayName("Parallel requests, including the very first of a year, should get unique consecutive codes")
    void parallelRequestsGetUniqueConsecutiveCodes() throws Exception {
        String prefix = freshPrefix();
        // Fewer threads than pooled connections: the first use of a year briefly needs a second connection each.
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                start.await();
                return take(prefix);
            }));
        }
        start.countDown();

        List<String> codes = new ArrayList<>();
        for (Future<String> result : results) {
            codes.add(result.get());
        }
        pool.shutdown();

        assertThat(codes).doesNotHaveDuplicates().hasSize(threads);
        List<Integer> numbers = codes.stream()
                .map(code -> Integer.parseInt(code.substring(code.lastIndexOf('-') + 1)))
                .sorted().collect(Collectors.toList());
        assertThat(numbers).containsExactlyElementsOf(java.util.stream.IntStream.rangeClosed(1, threads).boxed().toList());
    }

    @Test
    @DisplayName("Creating a counter that already exists should leave its value alone")
    void creatingAnExistingCounterDoesNotResetIt() {
        String prefix = freshPrefix();
        take(prefix);
        take(prefix);
        take(prefix);

        int created = new TransactionTemplate(transactionManager).execute(
                status -> sequences.createIfAbsent(prefix + "-" + java.time.LocalDate.now(AccountConstants.HOSPITAL_ZONE)
                        .getYear() % 100));

        assertThat(created).isZero();
        assertThat(take(prefix)).endsWith("-0004");
    }

    @Test
    @DisplayName("A number taken by a transaction that rolls back should be given out again")
    void rolledBackNumbersAreReused() {
        String prefix = freshPrefix();
        assertThat(take(prefix)).endsWith("-0001");

        new TransactionTemplate(transactionManager).execute(status -> {
            assertThat(generator.next(prefix)).endsWith("-0002");
            status.setRollbackOnly();
            return null;
        });

        assertThat(take(prefix)).endsWith("-0002");
    }

    @Test
    @DisplayName("Should refuse to run outside a transaction, where the lock would not protect anything")
    void requiresATransaction() {
        assertThatThrownBy(() -> generator.next(freshPrefix())).isInstanceOf(IllegalTransactionStateException.class);
    }
}
