package com.hpms.service.encounter.impl;

import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterAutoLockServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-18T03:00:00Z");

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterAutoLockServiceImpl service;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new EncounterAutoLockServiceImpl(encounterRepository, prescriptionRepository, audit,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static ClinicalEncounter encounter(String id, String status) {
        return ClinicalEncounter.builder().encounterId(id).status(status)
                .examDateTime(NOW.minusSeconds(30 * 3600L)).build();
    }

    private void expired(List<ClinicalEncounter> batch) {
        when(encounterRepository.findExpiredForLock(anyString(), any(Instant.class), any(Pageable.class)))
                .thenReturn(batch);
    }

    @Test
    @DisplayName("An unsigned visit past 24 hours is completed, locked, noted and audited as an automatic lock")
    void locksAnExpiredVisit() {
        ClinicalEncounter waiting = encounter("PK-1", "IN_PROGRESS");
        expired(List.of(waiting));

        int locked = service.lockExpired();

        assertThat(locked).isEqualTo(1);
        assertThat(waiting.getStatus()).isEqualTo("COMPLETED");
        assertThat(waiting.getIsLocked()).isTrue();
        assertThat(waiting.getLockedAt()).isEqualTo(NOW);
        assertThat(waiting.getCompletionTime()).isEqualTo(NOW);
        assertThat(waiting.getClosureNote()).isEqualTo("AUTO_LOCKED_24H_INACTIVITY");
        verify(audit).record(eq(null), eq("AUTO_LOCK"), eq("clinical_encounter"), eq("PK-1"),
                contains("IN_PROGRESS"));
    }

    @Test
    @DisplayName("The limit is 24 hours before now, read 100 visits at a time, and finished visits are not touched")
    void looksFor24HoursAndSkipsFinishedVisits() {
        expired(List.of());

        service.lockExpired();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(encounterRepository).findExpiredForLock(eq("COMPLETED"), cutoff.capture(), page.capture());
        assertThat(cutoff.getValue()).isEqualTo(NOW.minusSeconds(24 * 3600L));
        assertThat(page.getValue().getPageSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("The prescription drafts of the locked visits are cancelled, nothing else is")
    void cancelsTheDrafts() {
        expired(List.of(encounter("PK-1", "WAITING"), encounter("PK-2", "AWAITING_LAB")));
        when(prescriptionRepository.cancelDrafts(anyCollection(), anyString(), anyString(), any())).thenReturn(2);

        service.lockExpired();

        ArgumentCaptor<java.util.Collection<String>> ids = ArgumentCaptor.forClass(java.util.Collection.class);
        verify(prescriptionRepository).cancelDrafts(ids.capture(), eq("DRAFT"), eq("CANCELLED"), eq(NOW));
        assertThat(ids.getValue()).containsExactly("PK-1", "PK-2");
    }

    @Test
    @DisplayName("With nothing past the limit there is nothing to audit or cancel")
    void nothingToLock() {
        expired(List.of());

        assertThat(service.lockExpired()).isZero();

        verify(audit, never()).record(any(), any(), any(), any(), any());
        verify(prescriptionRepository, never()).cancelDrafts(any(), any(), any(), any());
    }

    @Test
    @DisplayName("A backlog larger than a batch is taken batch after batch until it is empty")
    void takesABacklogInBatches() {
        List<ClinicalEncounter> full = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            full.add(encounter("PK-A" + i, "WAITING"));
        }
        List<ClinicalEncounter> rest = List.of(encounter("PK-B1", "WAITING"), encounter("PK-B2", "WAITING"),
                encounter("PK-B3", "WAITING"));
        when(encounterRepository.findExpiredForLock(anyString(), any(Instant.class), any(Pageable.class)))
                .thenReturn(full, rest);

        assertThat(service.lockExpired()).isEqualTo(103);

        verify(encounterRepository, times(2)).findExpiredForLock(anyString(), any(Instant.class), any(Pageable.class));
    }

    @Test
    @DisplayName("One run stops after 50 batches, and the rest is left for the next run")
    void stopsAfterTheBatchLimit() {
        List<ClinicalEncounter> full = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            full.add(encounter("PK-" + i, "WAITING"));
        }
        expired(full);

        assertThat(service.lockExpired()).isEqualTo(5_000);

        verify(encounterRepository, times(50)).findExpiredForLock(anyString(), any(Instant.class), any(Pageable.class));
    }
}
