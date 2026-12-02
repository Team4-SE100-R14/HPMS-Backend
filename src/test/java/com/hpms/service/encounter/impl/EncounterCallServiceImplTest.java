package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.CalledEncounterResponse;
import com.hpms.dto.response.encounter.EncounterCalledEvent;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.encounter.EncounterQueueNotifier;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterCallServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-25T02:15:42Z");
    private static final String ENCOUNTER = "PK-26-0128";

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private AccountAuditRecorder audit;
    @Mock private EncounterQueueNotifier notifier;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterCallServiceImpl service;
    private MedicalStaff doctor;
    private ClinicalEncounter encounter;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Phan Huỳnh Hùng").build();
        Patient patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER).patient(patient)
                .department(Department.builder().departmentCode("DEP_OUTPATIENT").build())
                .queueNumber(3).status("WAITING").build();

        when(accessPolicy.staffIdOf("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(medicalStaffRepository.findByIdForUpdate("NV-26-0002")).thenReturn(Optional.of(doctor));
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(encounterRepository.existsByDoctor_StaffIdAndStatus("NV-26-0002", "IN_PROGRESS")).thenReturn(false);
        when(encounterRepository.startExamination(eq(ENCOUNTER), any(), any(), anyString(), anyString())).thenReturn(1);
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        service = new EncounterCallServiceImpl(encounterRepository, medicalStaffRepository, accessPolicy, audit,
                notifier, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private void assertRefusedWith(String code) {
        assertThatThrownBy(() -> service.callPatient(caller, ENCOUNTER))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void verifyNothingChangedAndNobodyTold() {
        verify(encounterRepository, never()).startExamination(anyString(), any(), any(), anyString(), anyString());
        verify(notifier, never()).notifyEncounterCalled(any());
    }

    // ---------------- the call ----------------

    @Test
    @DisplayName("A doctor calls a waiting patient in: the visit starts with that doctor at the time of the call")
    void callsThePatientIn() {
        CalledEncounterResponse called = service.callPatient(caller, ENCOUNTER);

        verify(encounterRepository).startExamination(ENCOUNTER, doctor, NOW, "WAITING", "IN_PROGRESS");
        assertThat(called.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(called.status()).isEqualTo("IN_PROGRESS");
        assertThat(called.patientId()).isEqualTo("BN-26-0001");
        assertThat(called.departmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(called.queueNumber()).isEqualTo(3);
        assertThat(called.doctor().staffId()).isEqualTo("NV-26-0002");
        assertThat(called.doctor().fullName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(called.startedAt()).isEqualTo(NOW);
        assertThat(called.notifyFailed()).isFalse();
    }

    @Test
    @DisplayName("The doctor's row is locked before the doctor's visits are looked at, and the visit is changed after")
    void locksTheDoctorFirst() {
        service.callPatient(caller, ENCOUNTER);

        InOrder inOrder = inOrder(medicalStaffRepository, encounterRepository);
        inOrder.verify(medicalStaffRepository).findByIdForUpdate("NV-26-0002");
        inOrder.verify(encounterRepository).existsByDoctor_StaffIdAndStatus("NV-26-0002", "IN_PROGRESS");
        inOrder.verify(encounterRepository).startExamination(eq(ENCOUNTER), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("The call is audited with the change of status and the doctor, and no clinical text")
    void callIsAudited() {
        service.callPatient(caller, ENCOUNTER);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("clinical_encounter"), eq(ENCOUNTER), diff.capture());
        assertThat(diff.getValue()).contains("WAITING", "IN_PROGRESS", "NV-26-0002");
    }

    @Test
    @DisplayName("The screens are told after the call, with the queue number and the doctor and with no name of the patient")
    void tellsTheScreens() {
        service.callPatient(caller, ENCOUNTER);

        ArgumentCaptor<EncounterCalledEvent> event = ArgumentCaptor.forClass(EncounterCalledEvent.class);
        verify(notifier).notifyEncounterCalled(event.capture());
        assertThat(event.getValue()).isEqualTo(
                new EncounterCalledEvent(ENCOUNTER, "DEP_OUTPATIENT", 3, "Phan Huỳnh Hùng", NOW));
        assertThat(event.getValue().toString()).doesNotContain("Nguyễn Văn An", "BN-26-0001");
    }

    @Test
    @DisplayName("A failure to tell the screens keeps the call and is reported to the doctor")
    void notifyFailureKeepsTheCall() {
        doThrow(new IllegalStateException("stream down")).when(notifier).notifyEncounterCalled(any());

        CalledEncounterResponse called = service.callPatient(caller, ENCOUNTER);

        assertThat(called.status()).isEqualTo("IN_PROGRESS");
        assertThat(called.notifyFailed()).isTrue();
    }

    // ---------------- who may call what ----------------

    @Test
    @DisplayName("An account with no staff profile is refused with ENC_009 before anything is read")
    void noStaffProfile() {
        when(accessPolicy.staffIdOf("usr_doctor")).thenReturn(Optional.empty());

        assertRefusedWith("ENC_009");

        verifyNoInteractions(medicalStaffRepository, encounterRepository);
        verifyNoInteractions(notifier);
    }

    @Test
    @DisplayName("A visit that does not exist is CLI_001")
    void unknownVisit() {
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.empty());

        assertRefusedWith("CLI_001");

        verifyNothingChangedAndNobodyTold();
    }

    @Test
    @DisplayName("A visit of a department that is not one of the doctor's is ENC_005, also when it has no department")
    void otherDepartment() {
        encounter.setDepartment(Department.builder().departmentCode("DEP_EMERGENCY").build());
        assertRefusedWith("ENC_005");

        encounter.setDepartment(null);
        assertRefusedWith("ENC_005");

        verifyNothingChangedAndNobodyTold();
    }

    @Test
    @DisplayName("A token with no departments at all is ENC_005")
    void tokenWithoutDepartments() {
        Caller noDepartments = new Caller("usr_doctor", "DOCTOR", null);

        assertThatThrownBy(() -> service.callPatient(noDepartments, ENCOUNTER))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("ENC_005"));

        verifyNothingChangedAndNobodyTold();
    }

    // ---------------- the visit is not waiting ----------------

    @Test
    @DisplayName("A visit another doctor is already examining is ENC_006, the patient was taken")
    void takenByAnotherDoctor() {
        for (String status : List.of("IN_PROGRESS", "AWAITING_LAB")) {
            encounter.setStatus(status);
            encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").fullName("Bác sĩ khác").build());

            assertRefusedWith("ENC_006");
        }

        verifyNothingChangedAndNobodyTold();
    }

    @Test
    @DisplayName("A visit that is not waiting and not taken by another doctor is ENC_007")
    void notWaiting() {
        encounter.setStatus("COMPLETED");
        assertRefusedWith("ENC_007");

        // the same doctor calling again a visit already in progress with them
        encounter.setStatus("IN_PROGRESS");
        encounter.setDoctor(doctor);
        assertRefusedWith("ENC_007");

        verifyNothingChangedAndNobodyTold();
    }

    @Test
    @DisplayName("When another doctor's call changes the visit after it was read, this call changes nothing "
            + "and is told ENC_006")
    void losesTheRace() {
        when(encounterRepository.startExamination(eq(ENCOUNTER), any(), any(), anyString(), anyString())).thenReturn(0);

        assertRefusedWith("ENC_006");

        verify(notifier, never()).notifyEncounterCalled(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    // ---------------- one patient at a time ----------------

    @Test
    @DisplayName("A doctor who is already examining a patient is ENC_008 and nothing is changed")
    void doctorIsBusy() {
        when(encounterRepository.existsByDoctor_StaffIdAndStatus("NV-26-0002", "IN_PROGRESS")).thenReturn(true);

        assertRefusedWith("ENC_008");

        verifyNothingChangedAndNobodyTold();
    }

    // ---------------- refusals are kept ----------------

    @Test
    @DisplayName("Every refusal is audited with its code, by the id of the visit, and a successful call is not")
    void refusalsAreAudited() {
        when(encounterRepository.existsByDoctor_StaffIdAndStatus("NV-26-0002", "IN_PROGRESS")).thenReturn(true);

        assertRefusedWith("ENC_008");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("UPDATE"), eq("clinical_encounter"), eq(ENCOUNTER),
                diff.capture());
        assertThat(diff.getValue()).contains("ENC_008");
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("An id longer than the audit column holds is cut before it is recorded")
    void longIdIsCut() {
        String longId = "PK-" + "9".repeat(80);
        when(encounterRepository.findById(longId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.callPatient(caller, longId)).isInstanceOf(AppException.class);

        ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), anyString(), anyString(), target.capture(), anyString());
        assertThat(target.getValue()).hasSize(50).isEqualTo(longId.substring(0, 50));
    }
}
