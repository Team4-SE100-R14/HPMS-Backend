package com.hpms.service.encounter.impl;

import com.hpms.dto.request.encounter.DeactivateAllergyRequest;
import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.RecordMedicalHistoryRequest;
import com.hpms.dto.request.encounter.UpdateBloodProfileRequest;
import com.hpms.dto.request.encounter.UpdateMedicalHistoryRequest;
import com.hpms.dto.response.encounter.BloodProfileResponse;
import com.hpms.dto.response.encounter.DeactivatedAllergyResponse;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.MedicalHistoryEntryResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.DrugAllergyHistory;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.MedicalHistory;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.MedicalHistoryStatus;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.repository.patient.DrugAllergyHistoryRepository;
import com.hpms.repository.patient.DrugAllergyRow;
import com.hpms.repository.patient.HealthRecordRepository;
import com.hpms.repository.patient.MedicalHistoryRepository;
import com.hpms.repository.patient.MedicalHistoryRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
    @Mock private Icd10DiagnosisRepository icd10Repository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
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
        Patient patient = Patient.builder().patientId(PATIENT).fullName("Nguyễn Văn An")
                .dateOfBirth(LocalDate.of(1985, 8, 15)).build();
        MedicalStaff doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Phan Huỳnh Hùng").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER).patient(patient).doctor(doctor)
                .status("IN_PROGRESS").isLocked(false).build();
        record = HealthRecord.builder().recordId(RECORD).patient(patient).build();

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(healthRecordRepository.findByPatient_PatientId(PATIENT)).thenReturn(Optional.of(record));
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of());
        when(encounterRepository.findByIdForUpdate(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(allergyRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(historyRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(codeGenerator.next("DU")).thenReturn("DU-26-0001");
        when(codeGenerator.next("TS")).thenReturn("TS-26-0001");
        when(medicationRepository.findByIsActiveTrue()).thenReturn(List.of(
                Medication.builder().medicationId("TH-1").activeIngredient("Amoxicillin").build()));
        when(icd10Repository.findById("E11")).thenReturn(Optional.of(Icd10Diagnosis.builder().icd10Code("E11")
                .diseaseNameVi("Đái tháo đường type 2").isChronicDisease(true).isActive(true).build()));
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of());
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        // the real policy: who may read is decided there, and this test checks that the service asks it
        accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, encounterRepository);
        service = new EncounterHealthRecordServiceImpl(encounterRepository, healthRecordRepository, allergyRepository,
                historyRepository, patientRepository, icd10Repository, medicationRepository, prescriptionRepository,
                accessPolicy, audit, codeGenerator,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private void assertRefusedWith(String code) {
        assertThatThrownBy(() -> service.read(caller, ENCOUNTER))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void verifyNothingOfThePatientWasRead() {
        verify(allergyRepository, never()).findActiveByPatientId(anyString());
        verify(historyRepository, never()).findRowsByRecordId(anyString());
        verify(audit, never()).record(anyString(), eq("VIEW"), anyString(), anyString(), anyString());
    }

    // ---------------- what is read ----------------

    @Test
    @DisplayName("The examining doctor reads the allergies (the most severe first) and the history")
    void readsTheRecord() {
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of(
                new DrugAllergyRow("DU-1", "Aspirin", "MILD", "Nổi mẩn nhẹ", LocalDate.of(2026, 10, 30)),
                new DrugAllergyRow("DU-1", "Penicillin", "ANAPHYLAXIS", "Sốc phản vệ", LocalDate.of(2026, 1, 5)),
                new DrugAllergyRow("DU-1", "Ibuprofen", "SEVERE", "Khó thở", LocalDate.of(2026, 9, 1)),
                new DrugAllergyRow("DU-1", "Paracetamol", "MODERATE", null, LocalDate.of(2026, 8, 1)),
                new DrugAllergyRow("DU-1", "Lạ", "UNKNOWN", null, LocalDate.of(2026, 11, 1))));
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of(
                new MedicalHistoryRow("TS-1", "I10", "Tăng huyết áp vô căn", LocalDate.of(2026, 3, 1), "Đang dùng amlodipine",
                        "ONGOING", true),
                new MedicalHistoryRow("TS-2", null, "Đau lưng", LocalDate.of(2024, 5, 2), "Tái phát", "ONGOING", false),
                new MedicalHistoryRow("TS-3", "J45", "Hen phế quản", LocalDate.of(2019, 7, 9), null, "TREATED", true)));

        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(response.patientId()).isEqualTo(PATIENT);
        assertThat(response.healthRecordId()).isEqualTo(RECORD);
        assertThat(response.allergies()).extracting(ExaminationHealthRecordResponse.Allergy::activeIngredient)
                .containsExactly("Penicillin", "Ibuprofen", "Paracetamol", "Aspirin", "Lạ");
        assertThat(response.allergies().get(0).severity()).isEqualTo("ANAPHYLAXIS");
        assertThat(response.allergies().get(0).manifestation()).isEqualTo("Sốc phản vệ");
        assertThat(response.medicalHistory()).extracting(ExaminationHealthRecordResponse.MedicalHistoryItem::conditionName)
                .containsExactly("Tăng huyết áp vô căn", "Đau lưng", "Hen phế quản");
        assertThat(response.medicalHistory())
                .extracting(ExaminationHealthRecordResponse.MedicalHistoryItem::chronicDisease)
                .containsExactly(true, false, true);
        ExaminationHealthRecordResponse.MedicalHistoryItem first = response.medicalHistory().get(0);
        assertThat(first.historyId()).isEqualTo("TS-1");
        assertThat(first.icd10Code()).isEqualTo("I10");
        assertThat(first.diagnosisDate()).isEqualTo(LocalDate.of(2026, 3, 1));
        assertThat(first.description()).isEqualTo("Đang dùng amlodipine");
        assertThat(first.status()).isEqualTo("ONGOING");
    }

    @Test
    @DisplayName("A record with nothing in it gives empty lists, never null")
    void emptyRecord() {
        ExaminationHealthRecordResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.allergies()).isEmpty();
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
                new DrugAllergyRow("DU-1", "Penicillin", "SEVERE", "Khó thở", LocalDate.of(2026, 1, 5))));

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

        assertRefusedWith("CLI_004");

        verifyNothingOfThePatientWasRead();
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("VIEW"), eq("health_record"), eq(ENCOUNTER), diff.capture());
        assertThat(diff.getValue()).contains("CLI_004");
    }

    @Test
    @DisplayName("A visit still waiting, one with no doctor, a completed one and a locked one are refused")
    void visitsThatAreNotBeingExamined() {
        encounter.setStatus("WAITING");
        assertRefusedWith("CLI_004");

        encounter.setStatus("IN_PROGRESS");
        encounter.setDoctor(null);
        assertRefusedWith("CLI_004");

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0002").build());
        encounter.setStatus("COMPLETED");
        assertRefusedWith("CLI_004");

        encounter.setStatus("IN_PROGRESS");
        encounter.setIsLocked(true);
        assertRefusedWith("CLI_004");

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

    // ---------------- recording an allergy ----------------

    private static RecordAllergyRequest allergy(String ingredient, AllergySeverity severity, LocalDate recordedDate) {
        return new RecordAllergyRequest(ingredient, severity, " Khó thở ", recordedDate);
    }

    private static void assertRefused(ThrowingCallable call, String code) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @Test
    @DisplayName("An allergy is saved in the formulary's spelling with today's date, its doctor and its visit, and the draft must be checked again")
    void recordsAnAllergy() {
        RecordedAllergyResponse response = service.recordAllergy(caller, ENCOUNTER,
                allergy("  amoxicillin ", AllergySeverity.SEVERE, null));

        ArgumentCaptor<DrugAllergyHistory> saved = ArgumentCaptor.forClass(DrugAllergyHistory.class);
        verify(allergyRepository).save(saved.capture());
        assertThat(saved.getValue().getAllergyId()).isEqualTo("DU-26-0001");
        assertThat(saved.getValue().getPatient().getPatientId()).isEqualTo(PATIENT);
        assertThat(saved.getValue().getActiveIngredient()).isEqualTo("Amoxicillin");
        assertThat(saved.getValue().getSeverity()).isEqualTo("SEVERE");
        assertThat(saved.getValue().getClinicalManifestation()).isEqualTo("Khó thở");
        assertThat(saved.getValue().getRecordedDate()).isEqualTo(LocalDate.of(2026, 11, 26));
        assertThat(saved.getValue().getIsActive()).isTrue();
        assertThat(saved.getValue().getRecordedByStaffId()).isEqualTo("NV-26-0002");
        assertThat(saved.getValue().getEncounterId()).isEqualTo(ENCOUNTER);
        assertThat(response.matchesFormulary()).isTrue();
        verify(prescriptionRepository).markChanged(ENCOUNTER, "DRAFT", NOW);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("ADD"), eq("drug_allergy_history"), eq("DU-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains(ENCOUNTER).doesNotContain("Amoxicillin").doesNotContain("Khó thở");
    }

    @Test
    @DisplayName("A substance outside the formulary is recorded as typed and reported as not matched")
    void recordsASubstanceOutsideTheFormulary() {
        RecordedAllergyResponse response = service.recordAllergy(caller, ENCOUNTER,
                allergy("Penicillin", AllergySeverity.ANAPHYLAXIS, LocalDate.of(2026, 1, 5)));

        assertThat(response.activeIngredient()).isEqualTo("Penicillin");
        assertThat(response.recordedDate()).isEqualTo(LocalDate.of(2026, 1, 5));
        assertThat(response.matchesFormulary()).isFalse();
    }

    @Test
    @DisplayName("The same substance is refused at the same or a milder severity, and accepted at a worse one")
    void sameSubstanceAgain() {
        when(allergyRepository.findActiveByPatientId(PATIENT)).thenReturn(List.of(
                new DrugAllergyRow("DU-1", "Amoxicillin", "MODERATE", null, LocalDate.of(2026, 1, 5))));

        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                allergy("AMOXICILLIN", AllergySeverity.MODERATE, null)), "ENC_010");
        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                allergy("Amoxicillin", AllergySeverity.MILD, null)), "ENC_010");
        verify(allergyRepository, never()).save(any());

        service.recordAllergy(caller, ENCOUNTER, allergy("Amoxicillin", AllergySeverity.ANAPHYLAXIS, null));
        verify(allergyRepository).save(any());
    }

    @Test
    @DisplayName("A date in the future or before the patient was born is refused")
    void impossibleDates() {
        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                allergy("Aspirin", AllergySeverity.MILD, LocalDate.of(2026, 11, 27))), "SYS_006");
        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E11", null, LocalDate.of(1985, 8, 14), MedicalHistoryStatus.ONGOING)), "SYS_006");

        verify(allergyRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
    }

    @Test
    @DisplayName("Only the doctor examining an open visit may add to the record; the refusal is recorded")
    void onlyTheExaminingDoctorRecords() {
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                allergy("Aspirin", AllergySeverity.MILD, null)), "CLI_004");
        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E11", null, LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING)), "CLI_004");

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0002").build());
        encounter.setIsLocked(true);
        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                allergy("Aspirin", AllergySeverity.MILD, null)), "CLI_004");

        verify(allergyRepository, never()).save(any());
        verify(historyRepository, never()).save(any());
        verify(audit, times(2)).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("drug_allergy_history"), eq(ENCOUNTER),
                anyString());
        verify(audit).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("medical_history"), eq(ENCOUNTER), anyString());
    }

    // ---------------- recording a condition ----------------

    private static RecordMedicalHistoryRequest condition(String code, String name, LocalDate diagnosed,
                                                         MedicalHistoryStatus status) {
        return new RecordMedicalHistoryRequest(code, name, diagnosed, " ", status);
    }

    @Test
    @DisplayName("A condition with a code takes its name and its chronic flag from the ICD-10 catalog")
    void recordsACodedCondition() {
        MedicalHistoryEntryResponse response = service.recordMedicalHistory(caller, ENCOUNTER,
                condition(" e11 ", "tiểu đường", LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING));

        assertThat(response.icd10Code()).isEqualTo("E11");
        assertThat(response.conditionName()).isEqualTo("Đái tháo đường type 2");
        assertThat(response.chronicDisease()).isTrue();
        ArgumentCaptor<MedicalHistory> saved = ArgumentCaptor.forClass(MedicalHistory.class);
        verify(historyRepository).save(saved.capture());
        assertThat(saved.getValue().getHistoryId()).isEqualTo("TS-26-0001");
        assertThat(saved.getValue().getHealthRecord().getRecordId()).isEqualTo(RECORD);
        assertThat(saved.getValue().getDescription()).isNull();
        assertThat(saved.getValue().getRecordedByStaffId()).isEqualTo("NV-26-0002");
        assertThat(saved.getValue().getEncounterId()).isEqualTo(ENCOUNTER);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("ADD"), eq("medical_history"), eq("TS-26-0001"), diff.capture());
        assertThat(diff.getValue()).doesNotContain("Đái tháo đường");
    }

    @Test
    @DisplayName("A condition without a code is saved by its name and is not chronic; with neither it is refused")
    void recordsAConditionWithoutACode() {
        MedicalHistoryEntryResponse response = service.recordMedicalHistory(caller, ENCOUNTER,
                condition(null, "  Mổ   ruột thừa ", LocalDate.of(2019, 7, 9), MedicalHistoryStatus.TREATED));

        assertThat(response.conditionName()).isEqualTo("Mổ ruột thừa");
        assertThat(response.icd10Code()).isNull();
        assertThat(response.chronicDisease()).isFalse();
        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition(" ", " ", LocalDate.of(2019, 7, 9), MedicalHistoryStatus.TREATED)), "SYS_006");
    }

    @Test
    @DisplayName("A code that is unknown or no longer used is refused")
    void codeOutsideTheCatalog() {
        when(icd10Repository.findById("E10")).thenReturn(Optional.of(Icd10Diagnosis.builder().icd10Code("E10")
                .diseaseNameVi("Đái tháo đường type 1").isActive(false).build()));

        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("X99", null, LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING)), "CLI_003");
        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E10", null, LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING)), "CLI_003");
    }

    @Test
    @DisplayName("A disease that is already ongoing, or already recorded on that day, is refused")
    void sameConditionAgain() {
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of(
                new MedicalHistoryRow("TS-4", "E11", "Đái tháo đường type 2", LocalDate.of(2024, 5, 2), null, "ONGOING", true),
                new MedicalHistoryRow("TS-5", null, "Gãy xương", LocalDate.of(2020, 1, 1), null, "PAST", false)));

        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E11", null, LocalDate.of(2025, 5, 2), MedicalHistoryStatus.ONGOING)), "ENC_011");
        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition(null, "gãy xương", LocalDate.of(2020, 1, 1), MedicalHistoryStatus.TREATED)), "ENC_011");
        verify(historyRepository, never()).save(any());

        // a second fracture on another day is a new entry
        service.recordMedicalHistory(caller, ENCOUNTER,
                condition(null, "Gãy xương", LocalDate.of(2023, 1, 1), MedicalHistoryStatus.TREATED));
        verify(historyRepository).save(any());
    }

    @Test
    @DisplayName("A locked health record takes no new condition")
    void lockedHealthRecord() {
        record.setStatus("LOCKED");

        assertRefused(() -> service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E11", null, LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING)), "ENC_012");
    }

    @Test
    @DisplayName("A patient with no health record is given one before the condition is saved")
    void createsTheMissingRecordBeforeSaving() {
        when(healthRecordRepository.findByPatient_PatientId(PATIENT))
                .thenReturn(Optional.empty(), Optional.of(record));
        when(codeGenerator.next("HSSK")).thenReturn("HSSK-26-0002");

        service.recordMedicalHistory(caller, ENCOUNTER,
                condition("E11", null, LocalDate.of(2024, 5, 2), MedicalHistoryStatus.ONGOING));

        verify(healthRecordRepository).saveAndFlush(any());
        verify(historyRepository).save(any());
    }

    // ---------------- stopping an allergy ----------------

    @Test
    @DisplayName("A stopped allergy is kept with its doctor, time and reason, and the draft must be checked again")
    void deactivatesAnAllergy() {
        DrugAllergyHistory recorded = DrugAllergyHistory.builder().allergyId("DU-26-0001")
                .activeIngredient("Amoxicillin").severity("SEVERE").build();
        when(allergyRepository.findByAllergyIdAndPatient_PatientIdAndIsActiveTrue("DU-26-0001", PATIENT))
                .thenReturn(Optional.of(recorded));

        DeactivatedAllergyResponse response = service.deactivateAllergy(caller, ENCOUNTER, "DU-26-0001",
                new DeactivateAllergyRequest(" Nhập nhầm hoạt chất "));

        assertThat(response.deactivatedAt()).isEqualTo(NOW);
        assertThat(recorded.getIsActive()).isFalse();
        assertThat(recorded.getDeactivatedByStaffId()).isEqualTo("NV-26-0002");
        assertThat(recorded.getDeactivatedAt()).isEqualTo(NOW);
        assertThat(recorded.getDeactivationReason()).isEqualTo("Nhập nhầm hoạt chất");
        verify(prescriptionRepository).markChanged(ENCOUNTER, "DRAFT", NOW);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("drug_allergy_history"), eq("DU-26-0001"),
                diff.capture());
        assertThat(diff.getValue()).doesNotContain("Amoxicillin").doesNotContain("Nhập nhầm");
    }

    @Test
    @DisplayName("An allergy that is not the patient's or no longer applies is not found, and the refusal is recorded")
    void allergyThatDoesNotApply() {
        assertRefused(() -> service.deactivateAllergy(caller, ENCOUNTER, "DU-26-0009",
                new DeactivateAllergyRequest("Nhầm")), "ENC_013");

        verify(prescriptionRepository, never()).markChanged(anyString(), anyString(), any());
        verify(audit).recordRefusal(eq("usr_doctor"), eq("UPDATE"), eq("drug_allergy_history"), eq(ENCOUNTER),
                anyString());
    }

    // ---------------- changing a condition ----------------

    private MedicalHistory recordedCondition(String status) {
        MedicalHistory history = MedicalHistory.builder().historyId("TS-26-0001").healthRecord(record)
                .icd10Code("E11").conditionName("Đái tháo đường type 2").diagnosisDate(LocalDate.of(2024, 5, 2))
                .description("Đang dùng metformin").status(status).build();
        when(historyRepository.findByHistoryIdAndHealthRecord_RecordId("TS-26-0001", RECORD))
                .thenReturn(Optional.of(history));
        return history;
    }

    @Test
    @DisplayName("Changing the status keeps the notes that were not sent, and the audit holds the old and the new status")
    void changesTheStatus() {
        MedicalHistory history = recordedCondition("ONGOING");

        MedicalHistoryEntryResponse response = service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001",
                new UpdateMedicalHistoryRequest(MedicalHistoryStatus.TREATED, null));

        assertThat(response.status()).isEqualTo("TREATED");
        assertThat(response.chronicDisease()).isTrue();
        assertThat(history.getDescription()).isEqualTo("Đang dùng metformin");
        assertThat(history.getUpdatedAt()).isEqualTo(NOW);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("medical_history"), eq("TS-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("ONGOING").contains("TREATED").doesNotContain("metformin");
    }

    @Test
    @DisplayName("An empty description clears the notes; sending what is already there changes and records nothing")
    void changesTheNotes() {
        MedicalHistory history = recordedCondition("ONGOING");

        service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001",
                new UpdateMedicalHistoryRequest(MedicalHistoryStatus.ONGOING, "Đang dùng metformin"));
        verify(audit, never()).record(anyString(), eq("UPDATE"), anyString(), anyString(), anyString());

        service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001", new UpdateMedicalHistoryRequest(null, " "));
        assertThat(history.getDescription()).isNull();
        assertThat(history.getStatus()).isEqualTo("ONGOING");
    }

    @Test
    @DisplayName("A disease cannot become ongoing again while another entry of it is ongoing")
    void alreadyOngoingInAnotherEntry() {
        MedicalHistory history = recordedCondition("TREATED");
        when(historyRepository.findRowsByRecordId(RECORD)).thenReturn(List.of(
                new MedicalHistoryRow("TS-26-0002", "E11", "Đái tháo đường type 2", LocalDate.of(2026, 1, 1), null,
                        "ONGOING", true),
                new MedicalHistoryRow("TS-26-0001", "E11", "Đái tháo đường type 2", LocalDate.of(2024, 5, 2), null,
                        "TREATED", true)));

        assertRefused(() -> service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001",
                new UpdateMedicalHistoryRequest(MedicalHistoryStatus.ONGOING, null)), "ENC_011");
        assertThat(history.getStatus()).isEqualTo("TREATED");
    }

    @Test
    @DisplayName("Nothing sent, an unknown entry, a locked record and another doctor's visit are all refused")
    void refusedChanges() {
        recordedCondition("ONGOING");
        UpdateMedicalHistoryRequest treated = new UpdateMedicalHistoryRequest(MedicalHistoryStatus.TREATED, null);

        assertRefused(() -> service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001",
                new UpdateMedicalHistoryRequest(null, null)), "SYS_006");
        assertRefused(() -> service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0009", treated), "ENC_013");
        record.setStatus("LOCKED");
        assertRefused(() -> service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001", treated), "ENC_012");
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertRefused(() -> service.updateMedicalHistory(caller, ENCOUNTER, "TS-26-0001", treated), "CLI_004");
        assertRefused(() -> service.deactivateAllergy(caller, ENCOUNTER, "DU-26-0001",
                new DeactivateAllergyRequest("Nhầm")), "CLI_004");
    }

    @Test
    @DisplayName("Recording or deactivating an allergy is refused when the health record is LOCKED, while read still works")
    void lockedHealthRecordBlocksAllergyMutationsButAllowsRead() {
        record.setStatus("LOCKED");
        record.setLockReason("Hồ sơ đóng lưu trữ");

        ExaminationHealthRecordResponse read = service.read(caller, ENCOUNTER);
        assertThat(read.healthRecordStatus()).isEqualTo("LOCKED");
        assertThat(read.healthRecordLockReason()).isEqualTo("Hồ sơ đóng lưu trữ");

        assertRefused(() -> service.recordAllergy(caller, ENCOUNTER,
                new RecordAllergyRequest("Penicillin", AllergySeverity.SEVERE, "Khó thở", null)), "ENC_012");
        assertRefused(() -> service.deactivateAllergy(caller, ENCOUNTER, "DU-26-0001",
                new DeactivateAllergyRequest("Nhầm")), "ENC_012");
        verify(allergyRepository, never()).save(any());
    }

    @Test
    @DisplayName("The examining doctor can update ABO blood type and Rh factor, audited on health_record")
    void updatesBloodProfile() {
        when(healthRecordRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        BloodProfileResponse updated = service.updateBloodProfile(caller, ENCOUNTER,
                new UpdateBloodProfileRequest("O", "Rh+"));

        assertThat(updated.healthRecordId()).isEqualTo(RECORD);
        assertThat(updated.bloodType()).isEqualTo("O");
        assertThat(updated.rhFactor()).isEqualTo("Rh+");
        assertThat(record.getBloodType()).isEqualTo("O");
        assertThat(record.getRhFactor()).isEqualTo("Rh+");
        assertThat(record.getUpdatedAt()).isEqualTo(NOW);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("health_record"), eq(RECORD), diff.capture());
        assertThat(diff.getValue()).contains("bloodType").contains("\"O\"").contains("rhFactor").contains("\"Rh+\"");

        ExaminationHealthRecordResponse read = service.read(caller, ENCOUNTER);
        assertThat(read.bloodType()).isEqualTo("O");
        assertThat(read.rhFactor()).isEqualTo("Rh+");
    }

    @Test
    @DisplayName("Invalid blood values, a locked health record, or another doctor are refused when updating blood profile")
    void refusesInvalidOrLockedBloodProfileUpdate() {
        assertRefused(() -> service.updateBloodProfile(caller, ENCOUNTER,
                new UpdateBloodProfileRequest("X", "Rh+")), "SYS_006");
        assertRefused(() -> service.updateBloodProfile(caller, ENCOUNTER,
                new UpdateBloodProfileRequest("A", "POSITIVE")), "SYS_006");

        record.setStatus("LOCKED");
        assertRefused(() -> service.updateBloodProfile(caller, ENCOUNTER,
                new UpdateBloodProfileRequest("AB", "Rh-")), "ENC_012");

        record.setStatus("ACTIVE");
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertRefused(() -> service.updateBloodProfile(caller, ENCOUNTER,
                new UpdateBloodProfileRequest("B", "Rh-")), "CLI_004");

        verify(healthRecordRepository, never()).save(any());
    }
}
