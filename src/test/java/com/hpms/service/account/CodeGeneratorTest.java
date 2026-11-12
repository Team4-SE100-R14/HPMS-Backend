package com.hpms.service.account;

import com.hpms.repository.auth.CodeSequenceRepository;
import com.hpms.support.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CodeGeneratorTest {

    @Mock private CodeSequenceRepository repository;
    @Mock private PlatformTransactionManager transactionManager;

    private MutableClock clock;
    private CodeGenerator generator;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-11-04T03:00:00Z"));
        generator = new CodeGenerator(repository, transactionManager, clock);
        when(repository.existsById(any())).thenReturn(true);
    }

    /** The counter as it reads after this call's own increment. */
    private void counterAfterIncrementIs(String key, int value) {
        when(repository.currentValue(key)).thenReturn(value);
    }

    @Test
    @DisplayName("Should start a year at 0001 and pad to four digits")
    void firstCodeOfTheYear() {
        counterAfterIncrementIs("NV-26", 1);

        assertThat(generator.next("NV")).isEqualTo("NV-26-0001");
    }

    @Test
    @DisplayName("Should advance the stored counter with one atomic increment and use the value it reads back")
    void continuesTheCounter() {
        counterAfterIncrementIs("NV-26", 42);

        assertThat(generator.next("NV")).isEqualTo("NV-26-0042");
        verify(repository).increment("NV-26");
    }

    @Test
    @DisplayName("Should grow wider than four digits instead of failing after 9999")
    void growsPastNineThousandNineHundredNinetyNine() {
        counterAfterIncrementIs("NV-26", 10000);

        assertThat(generator.next("NV")).isEqualTo("NV-26-10000");
    }

    @Test
    @DisplayName("Should use the hospital calendar for the year, not UTC")
    void yearFollowsTheHospitalCalendar() {
        // 17:30 UTC on New Year's Eve is already 00:30 on 1 January in Vietnam (UTC+7)
        clock = new MutableClock(Instant.parse("2026-12-31T17:30:00Z"));
        generator = new CodeGenerator(repository, transactionManager, clock);
        counterAfterIncrementIs("NV-27", 1);

        assertThat(generator.next("NV")).isEqualTo("NV-27-0001");
    }

    @Test
    @DisplayName("Should keep separate counters per prefix")
    void prefixesAreIndependent() {
        counterAfterIncrementIs("NV-26", 11);
        counterAfterIncrementIs("BN-26", 4);

        assertThat(generator.next("BN")).isEqualTo("BN-26-0004");
        assertThat(generator.next("NV")).isEqualTo("NV-26-0011");
        verify(repository).increment("BN-26");
        verify(repository).increment("NV-26");
    }

    @Test
    @DisplayName("Should create the counter row on first use of a year")
    void createsMissingRow() {
        when(repository.existsById("NV-26")).thenReturn(false);
        counterAfterIncrementIs("NV-26", 1);

        assertThat(generator.next("NV")).isEqualTo("NV-26-0001");
        verify(repository).createIfAbsent("NV-26");
    }

    @Test
    @DisplayName("Should carry on when another request created the row first")
    void toleratesLosingTheCreationRace() {
        when(repository.existsById("NV-26")).thenReturn(false);
        when(repository.createIfAbsent("NV-26")).thenThrow(new DataIntegrityViolationException("duplicate key"));
        counterAfterIncrementIs("NV-26", 8);

        assertThat(generator.next("NV")).isEqualTo("NV-26-0008");
    }

    @Test
    @DisplayName("Should not touch the database for creation when the row already exists")
    void doesNotCreateExistingRow() {
        counterAfterIncrementIs("NV-26", 1);

        generator.next("NV");

        verify(repository, never()).createIfAbsent(any());
    }
}
