package com.hpms.service.encounter.impl;

import com.hpms.config.CodeRedProperties;
import com.hpms.dto.response.encounter.IdentityDueResponse;
import com.hpms.repository.consultation.CodeRedReminderRepository;
import com.hpms.repository.consultation.CodeRedReminderRepository.DueIdentity;
import com.hpms.service.encounter.EncounterQueueNotifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CodeRedReminderServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-17T08:00:00Z");

    @Mock private CodeRedReminderRepository reminders;
    @Mock private EncounterQueueNotifier notifier;
    @Mock private PlatformTransactionManager transactionManager;

    private CodeRedReminderServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        // identity due 12 hours after the visit begins, reminder 1 hour before
        service = new CodeRedReminderServiceImpl(reminders, notifier,
                new CodeRedProperties(Duration.ofHours(12), Duration.ofHours(1), Duration.ofMinutes(30)),
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static DueIdentity visit(String encounterId, Instant startedAt) {
        return new DueIdentity(encounterId, "BN-26-0450", "CODE RED - 26-0450", startedAt);
    }

    @Test
    @DisplayName("Visits that began 11 hours ago or earlier are looked for: the identity is due within the hour")
    void looksForVisitsDueWithinTheReminderTime() {
        when(reminders.claimDue(any(Instant.class), any(Instant.class))).thenReturn(List.of());

        assertThat(service.remindDueSoon()).isZero();

        verify(reminders).claimDue(Instant.parse("2026-11-16T21:00:00Z"), NOW);
        verify(notifier, never()).identityDue(any(IdentityDueResponse.class));
    }

    @Test
    @DisplayName("Each visit found is reminded about, with its due time and the minutes left")
    void remindsAboutEachVisit() {
        when(reminders.claimDue(any(Instant.class), any(Instant.class))).thenReturn(List.of(
                visit("PK-26-0001", Instant.parse("2026-11-16T20:30:00Z")),     // due 08:30, 30 minutes left
                visit("PK-26-0002", Instant.parse("2026-11-16T20:00:00Z"))));   // due 08:00, no time left

        assertThat(service.remindDueSoon()).isEqualTo(2);

        ArgumentCaptor<IdentityDueResponse> sent = ArgumentCaptor.forClass(IdentityDueResponse.class);
        verify(notifier, times(2)).identityDue(sent.capture());
        assertThat(sent.getAllValues().get(0).encounterId()).isEqualTo("PK-26-0001");
        assertThat(sent.getAllValues().get(0).dueAt()).isEqualTo(Instant.parse("2026-11-17T08:30:00Z"));
        assertThat(sent.getAllValues().get(0).minutesLeft()).isEqualTo(30);
        assertThat(sent.getAllValues().get(0).temporaryName()).isEqualTo("CODE RED - 26-0450");
        assertThat(sent.getAllValues().get(1).minutesLeft()).isZero();
    }

    @Test
    @DisplayName("A visit already overdue is reminded about with no minutes left, never a negative number")
    void anOverdueVisitHasNoMinutesLeft() {
        when(reminders.claimDue(any(Instant.class), any(Instant.class)))
                .thenReturn(List.of(visit("PK-26-0003", Instant.parse("2026-11-16T10:00:00Z"))));

        service.remindDueSoon();

        ArgumentCaptor<IdentityDueResponse> sent = ArgumentCaptor.forClass(IdentityDueResponse.class);
        verify(notifier).identityDue(sent.capture());
        assertThat(sent.getValue().minutesLeft()).isZero();
    }

    @Test
    @DisplayName("A screen that cannot be told does not stop the other visits from being reminded about")
    void aFailureDoesNotStopTheOthers() {
        when(reminders.claimDue(any(Instant.class), any(Instant.class))).thenReturn(List.of(
                visit("PK-26-0001", Instant.parse("2026-11-16T20:30:00Z")),
                visit("PK-26-0002", Instant.parse("2026-11-16T20:20:00Z"))));
        doThrow(new IllegalStateException("no screen")).when(notifier)
                .identityDue(any(IdentityDueResponse.class));

        assertThat(service.remindDueSoon()).isEqualTo(2);

        verify(notifier, times(2)).identityDue(any(IdentityDueResponse.class));
    }
}
