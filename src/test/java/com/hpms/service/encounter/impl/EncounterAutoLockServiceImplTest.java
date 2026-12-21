package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.EncounterAutoLockedEvent;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.prescription.DraftPrescriptionCanceller;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.transfer.IssuedTransferCanceller;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class EncounterAutoLockServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");
    private static final Instant RECEIVED_UNTIL = Instant.parse("2026-12-15T03:00:00Z");

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private HospitalTransferRepository transferRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private EncounterQueueNotifier notifier;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterAutoLockServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EncounterAutoLockServiceImpl(encounterRepository,
                new DraftPrescriptionCanceller(prescriptionRepository, audit),
                new IssuedTransferCanceller(transferRepository, audit), audit, notifier,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private void overdue(String afterEncounterId, List<String> encounterIds) {
        when(encounterRepository.findOverdueEncounterIds(anyCollection(), eq(RECEIVED_UNTIL), eq(afterEncounterId),
                any(Limit.class))).thenReturn(encounterIds);
    }

    @Test
    @DisplayName("A visit that fails is left for the next run and does not stop the others")
    void oneFailureDoesNotStopTheOthers() {
        overdue("", List.of("PK-26-0001", "PK-26-0002"));
        ClinicalEncounter second = ClinicalEncounter.builder().encounterId("PK-26-0002").status("WAITING").build();
        when(encounterRepository.findByIdForUpdateSkipLocked("PK-26-0001"))
                .thenThrow(new CannotAcquireLockException("deadlock"));
        when(encounterRepository.findByIdForUpdateSkipLocked("PK-26-0002")).thenReturn(Optional.of(second));

        assertThat(service.lockOverdueEncounters()).isEqualTo(1);

        assertThat(second.getStatus()).isEqualTo("COMPLETED");
        verify(transactionManager).rollback(any());
    }

    @Test
    @DisplayName("A visit the doctor signed off after it was listed keeps the signature")
    void signedOffInTheMeantime() {
        overdue("", List.of("PK-26-0001"));
        ClinicalEncounter signed = ClinicalEncounter.builder().encounterId("PK-26-0001").status("COMPLETED")
                .isLocked(true).build();
        when(encounterRepository.findByIdForUpdateSkipLocked("PK-26-0001")).thenReturn(Optional.of(signed));

        assertThat(service.lockOverdueEncounters()).isZero();

        assertThat(signed.getClosureNote()).isNull();
        verifyNoInteractions(audit, prescriptionRepository, transferRepository, notifier);
    }

    @Test
    @DisplayName("A visit another request holds is passed by with a warning")
    void warnsAboutABusyVisit(CapturedOutput output) {
        overdue("", List.of("PK-26-0001"));
        when(encounterRepository.findByIdForUpdateSkipLocked("PK-26-0001")).thenReturn(Optional.empty());

        assertThat(service.lockOverdueEncounters()).isZero();

        assertThat(output).contains("WARN").contains("Encounter PK-26-0001 is being changed by another request");
        verifyNoInteractions(audit, notifier);
    }

    @Test
    @DisplayName("The screens are told after the commit, and the visit stays locked when they cannot be told")
    void tellsTheScreensAfterTheCommit() {
        overdue("", List.of("PK-26-0001"));
        when(encounterRepository.findByIdForUpdateSkipLocked("PK-26-0001")).thenReturn(Optional.of(
                ClinicalEncounter.builder().encounterId("PK-26-0001").status("WAITING").queueNumber(7)
                        .department(Department.builder().departmentCode("DEP_OUTPATIENT").build()).build()));
        EncounterAutoLockedEvent locked =
                new EncounterAutoLockedEvent("PK-26-0001", "DEP_OUTPATIENT", 7, "WAITING", NOW);
        doThrow(new IllegalStateException("stream down")).when(notifier).notifyEncounterAutoLocked(locked);

        assertThat(service.lockOverdueEncounters()).isEqualTo(1);

        InOrder order = inOrder(transactionManager, notifier);
        order.verify(transactionManager).commit(any());
        order.verify(notifier).notifyEncounterAutoLocked(locked);
    }

    @Test
    @DisplayName("A full batch is followed by the next one, which starts after the last code read")
    void readsEveryBatch() {
        List<String> firstBatch = IntStream.rangeClosed(1, 100).mapToObj("PK-26-%04d"::formatted).toList();
        overdue("", firstBatch);
        overdue("PK-26-0100", List.of("PK-26-0101"));
        when(encounterRepository.findByIdForUpdateSkipLocked(anyString())).thenAnswer(call -> Optional.of(
                ClinicalEncounter.builder().encounterId(call.getArgument(0)).status("IN_PROGRESS").build()));

        assertThat(service.lockOverdueEncounters()).isEqualTo(101);
    }
}
