package com.hpms.service.encounter.impl;

import com.hpms.dto.request.encounter.CodeRedRequest;
import com.hpms.dto.response.encounter.CodeRedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.QueueCounterRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.QueueViewer;
import com.hpms.service.encounter.TemporaryPatientCreator;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.ratelimit.AttemptLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CodeRedServiceImplTest {

    /** 20:30 UTC is already the next day in the hospital's time zone. */
    private static final Instant NOW = Instant.parse("2026-11-16T20:30:00Z");
    private static final String CONDITION = "Ngưng tim, ngưng thở tối khẩn";

    @Mock private DepartmentRepository departmentRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private QueueCounterRepository queueCounters;
    @Mock private CodeGenerator codeGenerator;
    @Mock private TemporaryPatientCreator patientCreator;
    @Mock private AccountAuditRecorder audit;
    @Mock private EncounterQueueNotifier notifier;
    @Mock private AttemptLimiter limiter;
    @Mock private PlatformTransactionManager transactionManager;

    private CodeRedServiceImpl service;

    @BeforeEach
    void setUp() {
        Patient patient = Patient.builder().patientId("BN-26-0450").fullName("CODE RED - 0450")
                .dateOfBirth(LocalDate.of(1900, 1, 1)).gender("OTHER").isTemporary(true).build();
        when(patientCreator.create())
                .thenReturn(HealthRecord.builder().recordId("HSSK-26-0450").patient(patient).build());
        when(departmentRepository.findById("DEP_EMERGENCY"))
                .thenReturn(Optional.of(Department.builder().departmentCode("DEP_EMERGENCY")
                        .departmentName("Khoa Cấp cứu").departmentType("X").build()));
        when(limiter.tryAcquire(anyString(), anyInt(), any(Duration.class))).thenReturn(true);
        when(codeGenerator.next("PK")).thenReturn("PK-26-0103");
        when(queueCounters.next(anyString(), any(LocalDate.class))).thenReturn(3);
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class))).thenAnswer(call -> call.getArgument(0));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new CodeRedServiceImpl(departmentRepository, encounterRepository, queueCounters, codeGenerator,
                patientCreator, audit, notifier, limiter, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static QueueViewer receptionist() {
        return new QueueViewer("usr_r", "RECEPTIONIST", Set.of());
    }

    private static CodeRedRequest request() {
        return new CodeRedRequest(CONDITION);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("A Code Red visit is an emergency visit of a temporary patient, waiting in the emergency queue")
    void createsTheVisit() {
        CodeRedResponse response = service.activate(request(), receptionist());

        assertThat(response.encounterId()).isEqualTo("PK-26-0103");
        assertThat(response.patientId()).isEqualTo("BN-26-0450");
        assertThat(response.temporaryName()).isEqualTo("CODE RED - 0450");
        assertThat(response.patientCondition()).isEqualTo(CONDITION);
        assertThat(response.departmentCode()).isEqualTo("DEP_EMERGENCY");
        assertThat(response.queueNumber()).isEqualTo(3);
        assertThat(response.priorityLevel()).isEqualTo(1);
        assertThat(response.status()).isEqualTo("WAITING");
        assertThat(response.notifyFailed()).isFalse();

        ArgumentCaptor<ClinicalEncounter> saved = ArgumentCaptor.forClass(ClinicalEncounter.class);
        verify(encounterRepository).saveAndFlush(saved.capture());
        ClinicalEncounter encounter = saved.getValue();
        assertThat(encounter.getIsCodeRed()).isTrue();
        assertThat(encounter.getAcuityCategory()).isEqualTo("EMERGENCY");
        assertThat(encounter.getPriorityLevel()).isEqualTo(1);
        assertThat(encounter.getQueueNumber()).isEqualTo(3);
        assertThat(encounter.getQueueDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(encounter.getChiefComplaint()).isEqualTo(CONDITION);
        assertThat(encounter.getPatient().getPatientId()).isEqualTo("BN-26-0450");
        assertThat(encounter.getHealthRecord().getRecordId()).isEqualTo("HSSK-26-0450");
        assertThat(encounter.getDoctor()).isNull();
    }

    @Test
    @DisplayName("The screens are told with a line that shows no age or gender, because those are placeholders")
    void announcesTheVisit() {
        service.activate(request(), receptionist());

        ArgumentCaptor<QueueItemResponse> item = ArgumentCaptor.forClass(QueueItemResponse.class);
        verify(notifier).queued(item.capture());
        assertThat(item.getValue().codeRed()).isTrue();
        assertThat(item.getValue().patientName()).isEqualTo("CODE RED - 0450");
        assertThat(item.getValue().patientAge()).isNull();
        assertThat(item.getValue().patientGender()).isNull();
        assertThat(item.getValue().departmentCode()).isEqualTo("DEP_EMERGENCY");
    }

    @Test
    @DisplayName("The audit entry says who and which patient, but never the medical condition")
    void auditsWithoutTheCondition() {
        service.activate(request(), receptionist());

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_r"), eq("ADD"), eq("clinical_encounter"), eq("PK-26-0103"), diff.capture());
        assertThat(diff.getValue()).contains("BN-26-0450", "codeRed", "temporaryPatient");
        assertThat(diff.getValue()).doesNotContain("Ngưng tim");
    }

    @Test
    @DisplayName("A failure to tell the screens does not undo the visit; the response says so")
    void aFailedAnnouncementKeepsTheVisit() {
        doThrow(new IllegalStateException("no id")).when(notifier).queued(any(QueueItemResponse.class));

        CodeRedResponse response = service.activate(request(), receptionist());

        assertThat(response.notifyFailed()).isTrue();
        assertThat(response.encounterId()).isEqualTo("PK-26-0103");
        verify(encounterRepository).saveAndFlush(any(ClinicalEncounter.class));
    }

    // ---------------- who may start one ----------------

    @Test
    @DisplayName("A nurse of the emergency department may start a Code Red visit")
    void anEmergencyNurseMayStart() {
        CodeRedResponse response = service.activate(request(),
                new QueueViewer("usr_n", "NURSE", Set.of("DEP_EMERGENCY")));

        assertThat(response.encounterId()).isEqualTo("PK-26-0103");
    }

    @Test
    @DisplayName("A nurse of another department, a doctor or anyone else is refused with ENC_009 before anything happens")
    void othersAreRefused() {
        QueueViewer[] others = {
                new QueueViewer("usr_n", "NURSE", Set.of("DEP_OUTPATIENT")),
                new QueueViewer("usr_n", "NURSE", Set.of()),
                new QueueViewer("usr_d", "DOCTOR", Set.of("DEP_EMERGENCY")),
                new QueueViewer("usr_a", "ADMIN", Set.of()),
                new QueueViewer("usr_p", "PATIENT", Set.of())
        };
        for (QueueViewer other : others) {
            assertRefusedWith(() -> service.activate(request(), other), "ENC_009");
        }
        verifyNoInteractions(limiter, patientCreator, encounterRepository, notifier);
    }

    // ---------------- limits and failures ----------------

    @Test
    @DisplayName("Starting too many Code Red visits in a short time is refused with ENC_006 and nothing is created")
    void rateLimited() {
        when(limiter.tryAcquire(eq("code-red:usr_r"), eq(5), eq(Duration.ofMinutes(10)))).thenReturn(false);

        assertRefusedWith(() -> service.activate(request(), receptionist()), "ENC_006");

        verifyNoInteractions(patientCreator, encounterRepository, notifier);
    }

    @Test
    @DisplayName("An emergency department that is missing or switched off is ENC_003 and creates nothing")
    void emergencyDepartmentUnavailable() {
        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.empty());
        assertRefusedWith(() -> service.activate(request(), receptionist()), "ENC_003");

        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.of(Department.builder()
                .departmentCode("DEP_EMERGENCY").departmentName("Khoa Cấp cứu").departmentType("X")
                .isActive(false).build()));
        assertRefusedWith(() -> service.activate(request(), receptionist()), "ENC_003");

        verify(encounterRepository, never()).saveAndFlush(any(ClinicalEncounter.class));
        verifyNoInteractions(notifier);
    }

    @Test
    @DisplayName("Losing a race on the queue number is tried again with a fresh transaction")
    void retriesARaceOnTheQueueNumber() {
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class)))
                .thenThrow(new DataIntegrityViolationException("uq_encounter_queue_number"))
                .thenAnswer(call -> call.getArgument(0));

        CodeRedResponse response = service.activate(request(), receptionist());

        assertThat(response.encounterId()).isEqualTo("PK-26-0103");
        verify(encounterRepository, times(2)).saveAndFlush(any(ClinicalEncounter.class));
    }

    @Test
    @DisplayName("After three lost attempts the caller is told the system is busy (ENC_004)")
    void givesUpWhenBusy() {
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class)))
                .thenThrow(new DataIntegrityViolationException("uq_encounter_queue_number"));

        assertRefusedWith(() -> service.activate(request(), receptionist()), "ENC_004");

        verify(encounterRepository, times(3)).saveAndFlush(any(ClinicalEncounter.class));
        verifyNoInteractions(notifier);
    }
}
