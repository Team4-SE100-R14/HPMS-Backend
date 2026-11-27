package com.hpms.service.encounter.impl;

import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.ChronicConditionRow;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterHealthRecordServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-26T03:00:00Z");
    private static final String ENCOUNTER = "PK-26-0128";
    private static final String PATIENT = "BN-26-0001";
    private static final String RECORD = "HSSK-26-0001";

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private HealthRecordRepository healthRecordRepository;
    @Mock private DrugAllergyHistoryRepository allergyRepository;
    @Mock private MedicalHistoryRepository historyRepository;
    @Mock private PatientRepository patientRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private CodeGenerator codeGenerator;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterAccessPolicy accessPolicy;
    private EncounterHealthRecordServiceImpl service;
    private ClinicalEncounter encounter;
    private HealthRecord record;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        Patient patient = Patient.builder().patientId(PATIENT).fullName("Nguyễn Văn An").build();
        MedicalStaff doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Phan Huỳnh Hùng").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER).patient(patient).doctor(doctor)
                .status("IN_PROGRESS").isLocked(false).build();
        record = HealthRecord.builder().recordId(RECORD).patient(patient).build();

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(healthRecordRepository.findByPatient_PatientId(PATIENT)).thenReturn(Optional.of(record));
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of());
        when(encounterRepository.findChronicConditions(PATIENT, "COMPLETED")).thenReturn(List.of());
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of());
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        // the real policy: who may read is decided there, and this test checks that the service asks it
        accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, encounterRepository);
        service = new EncounterHealthRecordServiceImpl(encounterRepository, healthRecordRepository, allergyRepository,
                historyRepository, patientRepository, accessPolicy, audit, codeGenerator,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private void assertRefusedWith(String code) {
        assertThatThrownBy(() -> service.read(caller, ENCOUNTER))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void verifyNothingOfThePatientWasRead() {
        verify(allergyRepository, never()).findActiveByPatientId(anyString());
        verify(encounterRepository, never()).findChronicConditions(anyString(), anyString());
        verify(historyRepository, never()).findRowsByRecordId(anyString());
        verify(audit, never()).record(anyString(), eq("VIEW"), anyString(), anyString(), anyString());
    }

    // ---------------- what is read ----------------

    @Test
    @DisplayName("The examining doctor reads the allergies (the most severe first), the chronic diseases and the history")
    void readsTheRecord() {
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of(
                new DrugAllergyRow("Aspirin", "MILD", "Nổi mẩn nhẹ", LocalDate.of(2026, 10, 30)),
                new DrugAllergyRow("Penicillin", "ANAPHYLAXIS", "Sốc phản vệ", LocalDate.of(2026, 1, 5)),
                new DrugAllergyRow("Ibuprofen", "SEVERE", "Khó thở", LocalDate.of(2026, 9, 1)),
                new DrugAllergyRow("Paracetamol", "MODERATE", null, LocalDate.of(2026, 8, 1)),
                new DrugAllergyRow("Lạ", "UNKNOWN", null, LocalDate.of(2026, 11, 1))));
        when(encounterRepository.findChronicConditions(PATIENT, "COMPLETED")).thenReturn(List.of(
                new ChronicConditionRow("I10", "Tăng huyết áp vô căn", Instant.parse("2026-03-01T01:00:00Z"),
                        Instant.parse("2026-10-01T17:30:00Z"))));
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of(
                new MedicalHistoryRow("Đái tháo đường type 2", LocalDate.of(2024, 5, 2), "Đang dùng metformin", "ONGOING"),
                new MedicalHistoryRow("Viêm ruột thừa", LocalDate.of(2019, 7, 9), null, "TREATED")));

        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(response.patientId()).isEqualTo(PATIENT);
        assertThat(response.healthRecordId()).isEqualTo(RECORD);
        assertThat(response.allergies()).extracting(ExaminationHealthRecordResponse.Allergy::activeIngredient)
                .containsExactly("Penicillin", "Ibuprofen", "Paracetamol", "Aspirin", "Lạ");
        assertThat(response.allergies().get(0).severity()).isEqualTo("ANAPHYLAXIS");
        assertThat(response.allergies().get(0).manifestation()).isEqualTo("Sốc phản vệ");
        assertThat(response.chronicConditions()).hasSize(1);
        ExaminationHealthRecordResponse.ChronicCondition chronic = response.chronicConditions().get(0);
        assertThat(chronic.icd10Code()).isEqualTo("I10");
        assertThat(chronic.diseaseName()).isEqualTo("Tăng huyết áp vô căn");
        assertThat(chronic.firstDiagnosedDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        // 17:30 UTC is already the next day in the hospital's time zone
        assertThat(chronic.lastDiagnosedDate()).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(response.medicalHistory()).extracting(ExaminationHealthRecordResponse.MedicalHistoryItem::conditionName)
                .containsExactly("Đái tháo đường type 2", "Viêm ruột thừa");
        assertThat(response.medicalHistory().get(0).status()).isEqualTo("ONGOING");
    }

    @Test
    @DisplayName("A record with nothing in it gives empty lists, never null")
    void emptyRecord() {
        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.allergies()).isEmpty();
        assertThat(response.chronicConditions()).isEmpty();
        assertThat(response.medicalHistory()).isEmpty();
    }

    @Test
    @DisplayName("A visit that is waiting for results is still examined by its doctor, who may read the record")
    void doctorOfAVisitWaitingForResults() {
        encounter.setStatus("AWAITING_LAB");

        assertThat(service.read(caller, ENCOUNTER).patientId()).isEqualTo(PATIENT);
    }

    @Test
    @DisplayName("Every read is recorded with the counts and without the clinical text")
    void auditsTheRead() {
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of(
                new DrugAllergyRow("Penicillin", "SEVERE", "Khó thở", LocalDate.of(2026, 1, 5))));

        service.read(caller, ENCOUNTER);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("VIEW"), eq("health_record"), eq(PATIENT), diff.capture());
        assertThat(diff.getValue()).contains(ENCOUNTER).contains("allergyCount")
                .doesNotContain("Penicillin").doesNotContain("Khó thở");
        verify(audit, never()).recordRefusal(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    // ---------------- who may read ----------------

    @Test
    @DisplayName("A doctor who is not the one examining the visit is refused, and nothing of the patient is read")
    void anotherDoctorIsRefused() {
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").fullName("Bác sĩ khác").build());

        assertRefusedWith("ENC_010");

        verifyNothingOfThePatientWasRead();
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("VIEW"), eq("health_record"), eq(ENCOUNTER), diff.capture());
        assertThat(diff.getValue()).contains("ENC_010");
    }

    @Test
    @DisplayName("A visit still waiting, one with no doctor, a completed one and a locked one are refused")
    void visitsThatAreNotBeingExamined() {
        encounter.setStatus("WAITING");
        assertRefusedWith("ENC_010");

        encounter.setStatus("IN_PROGRESS");
        encounter.setDoctor(null);
        assertRefusedWith("ENC_010");

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0002").build());
        encounter.setStatus("COMPLETED");
        assertRefusedWith("ENC_010");

        encounter.setStatus("IN_PROGRESS");
        encounter.setIsLocked(true);
        assertRefusedWith("ENC_010");

        verifyNothingOfThePatientWasRead();
    }

    @Test
    @DisplayName("An account without a staff profile is refused with ENC_009, and the visit is not even looked up")
    void accountWithoutStaffProfile() {
        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.empty());

        assertRefusedWith("ENC_009");

        verifyNoInteractions(encounterRepository);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("VIEW"), eq("health_record"), eq(ENCOUNTER), anyString());
    }

    @Test
    @DisplayName("A visit that does not exist is not found")
    void unknownVisit() {
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.empty());

        assertRefusedWith("CLI_001");

        verifyNothingOfThePatientWasRead();
    }

    // ---------------- a patient with no health record ----------------

    @Test
    @DisplayName("A patient with no health record is given an empty one, the creation is recorded, and the read goes on")
    void createsTheMissingRecord() {
        when(healthRecordRepository.findByPatient_PatientId(PATIENT))
                .thenReturn(Optional.empty(), Optional.of(record));
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0002");
        when(patientRepository.getReferenceById(PATIENT)).thenReturn(record.getPatient());

        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        ArgumentCaptor<HealthRecord> created = ArgumentCaptor.forClass(HealthRecord.class);
        verify(healthRecordRepository).saveAndFlush(created.capture());
        assertThat(created.getValue().getRecordId()).isEqualTo("HSSK-26-0002");
        assertThat(created.getValue().getPatient().getPatientId()).isEqualTo(PATIENT);
        assertThat(created.getValue().getCreatedDate()).isEqualTo(LocalDate.of(2026, 11, 26));
        verify(audit).record(eq("usr_doctor"), eq("ADD"), eq("health_record"), eq(PATIENT), anyString());
        verify(audit).record(eq("usr_doctor"), eq("VIEW"), eq("health_record"), eq(PATIENT), anyString());
        assertThat(response.allergies()).isEmpty();
    }

    @Test
    @DisplayName("Two doctors reaching a patient with no record: the one that loses to the unique record reads the other's")
    void anotherRequestCreatedTheRecordFirst() {
        when(healthRecordRepository.findByPatient_PatientId(PATIENT))
                .thenReturn(Optional.empty(), Optional.of(record));
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0002");
        when(healthRecordRepository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("unique"));

        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.healthRecordId()).isEqualTo(RECORD);
        verify(audit, never()).record(anyString(), eq("ADD"), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A record that is still missing after it was created is refused with ENC_002, never with data")
    void recordStillMissing() {
        when(healthRecordRepository.findByPatient_PatientId(PATIENT)).thenReturn(Optional.empty());
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0002");

        assertRefusedWith("ENC_002");

        verify(healthRecordRepository, times(2)).findByPatient_PatientId(PATIENT);
        verifyNothingOfThePatientWasRead();
    }
}
