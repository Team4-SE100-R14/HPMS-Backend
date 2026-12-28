package com.hpms.service.encounter.impl;

import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.QueueCounterRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.encounter.ReceptionGate;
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
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterIntakeServiceImplTest {

    /** 2026-11-16 20:30 UTC is already the next day, 17 November 03:30, in the hospital's time zone. */
    private static final Instant NOW = Instant.parse("2026-11-16T20:30:00Z");

    @Mock private PatientRepository patientRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private QueueCounterRepository queueNumbers;
    @Mock private AccountAuditRecorder audit;
    @Mock private EncounterQueueNotifier notifier;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterIntakeServiceImpl service;

    @BeforeEach
    void setUp() {
        Patient patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An")
                .dateOfBirth(LocalDate.of(1985, 8, 15)).gender("MALE").build();
        when(patientRepository.findById("BN-26-0001")).thenReturn(Optional.of(patient));
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001"))
                .thenReturn(Optional.of(HealthRecord.builder().recordId("HSSK-26-0001").patient(patient).build()));
        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.of(department("DEP_EMERGENCY",
                "Khoa Cấp cứu")));
        when(departmentRepository.findById("DEP_OUTPATIENT")).thenReturn(Optional.of(department("DEP_OUTPATIENT",
                "Khoa Khám ngoại trú")));
        when(encounterRepository.existsByPatient_PatientIdAndStatusIn(anyString(), anyCollection())).thenReturn(false);
        when(inpatientRepository.existsByHealthRecordAndStatusIn(anyString(), anyCollection())).thenReturn(false);
        when(codeGenerator.next("PK")).thenReturn("PK-26-0001");
        when(queueNumbers.nextQueueNumber(anyString(), any(LocalDate.class))).thenReturn(7);
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class))).thenAnswer(call -> call.getArgument(0));
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        service = new EncounterIntakeServiceImpl(patientRepository, healthRecordRepository, departmentRepository,
                encounterRepository, inpatientRepository, codeGenerator, queueNumbers, audit, notifier,
                Clock.fixed(NOW, ZoneOffset.UTC), new ReceptionGate(5, Duration.ofSeconds(5)), transactionManager);
    }

    private static Department department(String code, String name) {
        return Department.builder().departmentCode(code).departmentName(name).departmentType("X").build();
    }

    private static CreateEncounterRequest request(String acuity) {
        return new CreateEncounterRequest("BN-26-0001", "Sốt cao liên tục 3 ngày", acuity);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    // ---------------- waiting for a turn ----------------

    @Test
    @DisplayName("A reception that cannot get its turn is told the system is busy, before anything is read or saved")
    void refusedWhenNoTurnComes() {
        ReceptionGate fullGate = new ReceptionGate(1, Duration.ofMillis(50));
        EncounterIntakeServiceImpl waiting = new EncounterIntakeServiceImpl(patientRepository, healthRecordRepository,
                departmentRepository, encounterRepository, inpatientRepository, codeGenerator, queueNumbers, audit, notifier,
                Clock.fixed(NOW, ZoneOffset.UTC), fullGate, transactionManager);

        // the only turn is taken here, so the reception inside has to wait for it and gives up
        fullGate.enter(() -> {
            assertRefusedWith(() -> waiting.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_004");
            return null;
        });

        verify(patientRepository, never()).findById(anyString());
        verify(codeGenerator, never()).next(anyString());
        verify(encounterRepository, never()).saveAndFlush(any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }

    @Test
    @DisplayName("The turn is given back after a reception, whether it was served or refused")
    void turnIsGivenBack() {
        ReceptionGate oneAtATime = new ReceptionGate(1, Duration.ofMillis(200));
        EncounterIntakeServiceImpl single = new EncounterIntakeServiceImpl(patientRepository, healthRecordRepository,
                departmentRepository, encounterRepository, inpatientRepository, codeGenerator, queueNumbers, audit, notifier,
                Clock.fixed(NOW, ZoneOffset.UTC), oneAtATime, transactionManager);
        when(patientRepository.findById("BN-26-0404")).thenReturn(Optional.empty());

        assertRefusedWith(() -> single.receiveIntoQueue(
                new CreateEncounterRequest("BN-26-0404", "Ho kéo dài", "NON_EMERGENCY"), "usr_receptionist"),
                "PAT_001");
        assertThat(single.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist").queueNumber()).isEqualTo(7);
    }

    // ---------------- routing ----------------

    @Test
    @DisplayName("An emergency goes to the emergency department with priority 1 and is stored as waiting")
    void emergencyJoinsTheEmergencyQueue() {
        EncounterQueuedResponse response = service.receiveIntoQueue(request("EMERGENCY"), "usr_receptionist");

        assertThat(response.departmentCode()).isEqualTo("DEP_EMERGENCY");
        assertThat(response.priorityLevel()).isEqualTo(1);
        assertThat(response.queueNumber()).isEqualTo(7);
        assertThat(response.encounterId()).isEqualTo("PK-26-0001");
        assertThat(response.status()).isEqualTo("WAITING");
        assertThat(response.notifyFailed()).isFalse();

        ArgumentCaptor<ClinicalEncounter> saved = ArgumentCaptor.forClass(ClinicalEncounter.class);
        verify(encounterRepository).saveAndFlush(saved.capture());
        ClinicalEncounter encounter = saved.getValue();
        assertThat(encounter.getDepartment().getDepartmentCode()).isEqualTo("DEP_EMERGENCY");
        assertThat(encounter.getAcuityCategory()).isEqualTo("EMERGENCY");
        assertThat(encounter.getPriorityLevel()).isEqualTo(1);
        assertThat(encounter.getQueueNumber()).isEqualTo(7);
        assertThat(encounter.getStatus()).isEqualTo("WAITING");
        assertThat(encounter.getDoctor()).isNull();
        assertThat(encounter.getChiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
    }

    @Test
    @DisplayName("Any other visit goes to the outpatient department with priority 2")
    void nonEmergencyJoinsTheOutpatientQueue() {
        EncounterQueuedResponse response = service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist");

        assertThat(response.departmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(response.priorityLevel()).isEqualTo(2);
        assertThat(response.departmentName()).isEqualTo("Khoa Khám ngoại trú");
    }

    @Test
    @DisplayName("The queue number is taken for the department and the hospital's calendar day, not UTC")
    void numbersFollowTheHospitalDay() {
        service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist");

        // 20:30 UTC on 16 November is 03:30 on 17 November in Vietnam
        verify(queueNumbers).nextQueueNumber("DEP_OUTPATIENT", LocalDate.of(2026, 11, 17));
        ArgumentCaptor<ClinicalEncounter> saved = ArgumentCaptor.forClass(ClinicalEncounter.class);
        verify(encounterRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getQueueDate()).isEqualTo(LocalDate.of(2026, 11, 17));
    }

    @Test
    @DisplayName("The reception is audited with who, which visit and where, and with no free text")
    void auditsTheReception() {
        service.receiveIntoQueue(request("EMERGENCY"), "usr_receptionist");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_receptionist"), eq("ADD"), eq("clinical_encounter"), eq("PK-26-0001"),
                diff.capture());
        assertThat(diff.getValue()).contains("DEP_EMERGENCY").contains("EMERGENCY").doesNotContain("Sốt cao");
    }

    // ---------------- refusals ----------------

    @Test
    @DisplayName("An unknown patient is refused and nothing is saved")
    void unknownPatient() {
        CreateEncounterRequest unknown = new CreateEncounterRequest("BN-26-9999", "Ho kéo dài", "NON_EMERGENCY");

        assertRefusedWith(() -> service.receiveIntoQueue(unknown, "usr_receptionist"), "PAT_001");

        verify(encounterRepository, never()).saveAndFlush(any());
        verify(queueNumbers, never()).nextQueueNumber(anyString(), any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }

    @Test
    @DisplayName("A patient without a health record is refused")
    void noHealthRecord() {
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001")).thenReturn(Optional.empty());

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_002");

        verify(encounterRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("A patient who already has an open visit is refused before a number is taken")
    void openEncounterExists() {
        when(encounterRepository.existsByPatient_PatientIdAndStatusIn(eq("BN-26-0001"), anyCollection()))
                .thenReturn(true);

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_001");

        verify(queueNumbers, never()).nextQueueNumber(anyString(), any());
        verify(encounterRepository, never()).saveAndFlush(any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }

    @Test
    @DisplayName("A department that is missing or switched off refuses the reception")
    void departmentUnavailable() {
        Department off = department("DEP_OUTPATIENT", "Khoa Khám ngoại trú");
        off.setIsActive(false);
        when(departmentRepository.findById("DEP_OUTPATIENT")).thenReturn(Optional.of(off));

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_003");

        when(departmentRepository.findById("DEP_EMERGENCY")).thenReturn(Optional.empty());
        assertRefusedWith(() -> service.receiveIntoQueue(request("EMERGENCY"), "usr_receptionist"), "ENC_003");
    }

    // ---------------- races and a busy database ----------------

    @Test
    @DisplayName("When a unique index refuses the row because the patient is now open, the answer is ENC_001")
    void raceOnTheSamePatient() {
        when(encounterRepository.existsByPatient_PatientIdAndStatusIn(eq("BN-26-0001"), anyCollection()))
                .thenReturn(false, true);
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class)))
                .thenThrow(new DataIntegrityViolationException("uq_encounter_one_open_per_patient"));

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_001");

        verify(encounterRepository, times(1)).saveAndFlush(any());
    }

    @Test
    @DisplayName("Losing a race on the queue number is retried and then succeeds")
    void retriesWhenTheNumberWasTaken() {
        when(encounterRepository.saveAndFlush(any(ClinicalEncounter.class)))
                .thenThrow(new DataIntegrityViolationException("uq_encounter_queue_number"))
                .thenAnswer(call -> call.getArgument(0));

        EncounterQueuedResponse response = service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist");

        assertThat(response.encounterId()).isEqualTo("PK-26-0001");
        verify(encounterRepository, times(2)).saveAndFlush(any());
    }

    @Test
    @DisplayName("After three busy attempts the receptionist is told the system is busy")
    void givesUpAfterThreeAttempts() {
        when(queueNumbers.nextQueueNumber(anyString(), any(LocalDate.class))).thenThrow(new CannotAcquireLockException("busy"));

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_004");

        verify(queueNumbers, times(3)).nextQueueNumber(anyString(), any());
        verify(encounterRepository, never()).saveAndFlush(any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }

    // ---------------- the screens of the department ----------------

    @Test
    @DisplayName("The department is told after the visit is saved, with no citizen ID or phone number")
    void tellsTheDepartment() {
        service.receiveIntoQueue(request("EMERGENCY"), "usr_receptionist");

        ArgumentCaptor<QueueItemResponse> item = ArgumentCaptor.forClass(QueueItemResponse.class);
        verify(notifier).notifyEncounterQueued(item.capture());
        assertThat(item.getValue().departmentCode()).isEqualTo("DEP_EMERGENCY");
        assertThat(item.getValue().queueNumber()).isEqualTo(7);
        assertThat(item.getValue().patientName()).isEqualTo("Nguyễn Văn An");
        assertThat(item.getValue().status()).isEqualTo("WAITING");
        assertThat(item.getValue().queueDate()).isEqualTo(LocalDate.of(2026, 11, 17));
        assertThat(item.getValue().priorityLevel()).isEqualTo(1);
        assertThat(QueueItemResponse.class.getRecordComponents()).extracting(c -> c.getName())
                .doesNotContain("citizenId", "phoneNumber", "address", "patientDateOfBirth");
    }

    @Test
    @DisplayName("A failure to tell the screens keeps the visit and is reported to the receptionist")
    void notifierFailureKeepsTheVisit() {
        doThrow(new IllegalStateException("stream down")).when(notifier).notifyEncounterQueued(any());

        EncounterQueuedResponse response = service.receiveIntoQueue(request("EMERGENCY"), "usr_receptionist");

        assertThat(response.notifyFailed()).isTrue();
        assertThat(response.queueNumber()).isEqualTo(7);
        verify(encounterRepository).saveAndFlush(any());
        verify(audit).record(anyString(), anyString(), anyString(), contains("PK-26-0001"), anyString());
    }

    @Test
    @DisplayName("Intake is refused with ENC_012 when the patient's lifetime health record is LOCKED")
    void refusedWhenHealthRecordIsLocked() {
        HealthRecord lockedRecord = HealthRecord.builder()
                .recordId("HSSK-26-0001")
                .status("LOCKED")
                .lockReason("Hồ sơ đã đóng")
                .build();
        when(healthRecordRepository.findByPatient_PatientId("BN-26-0001")).thenReturn(Optional.of(lockedRecord));

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_012");

        verify(encounterRepository, never()).saveAndFlush(any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }

    @Test
    @DisplayName("Intake is refused with ENC_014 when the patient has an active inpatient admission")
    void refusedWhenActiveInpatientExists() {
        when(inpatientRepository.existsByHealthRecordAndStatusIn(eq("HSSK-26-0001"), anyCollection()))
                .thenReturn(true);

        assertRefusedWith(() -> service.receiveIntoQueue(request("NON_EMERGENCY"), "usr_receptionist"), "ENC_014");

        verify(encounterRepository, never()).saveAndFlush(any());
        verify(notifier, never()).notifyEncounterQueued(any());
    }
}
