package com.hpms.service.inpatient.impl;

import com.hpms.common.Idempotent;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.PiiConstants;
import com.hpms.dto.request.inpatient.AdmitPatientRequest;
import com.hpms.dto.response.inpatient.AdmissionResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.inpatient.InpatientRecord;
import com.hpms.entity.patient.HealthRecord;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.DepartmentRepository;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.EncounterAccessPolicy;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The admission of a patient from a visit: what it writes, every refusal and the order they are decided in. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InpatientAdmissionServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-05T03:20:00Z");
    private static final String USER_ID = "usr_doctor";
    private static final String DOCTOR_ID = "NV-26-0002";
    private static final String ATTENDING_ID = "NV-26-0005";
    private static final String ENCOUNTER_ID = "PK-26-0089";
    private static final String PATIENT_ID = "BN-26-0901";
    private static final String HEALTH_RECORD_ID = "rec_BN-26-0901";
    private static final String WARD_CODE = "DEP_INPATIENT";
    private static final String ICD10_CODE = "J18";
    private static final String NEW_ADMISSION_CODE = "BA-26-0059";
    private static final String KEY = "0f8b2c4e-9a1d-4c7e";
    private static final String DIAGNOSIS = "Viêm phổi cộng đồng mức độ vừa";

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private InpatientRecordRepository inpatientRepository;
    @Mock private DepartmentRepository departmentRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private Icd10DiagnosisRepository diagnosisRepository;
    @Mock private ParaclinicalOrderRepository paraclinicalOrderRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private HospitalTransferRepository transferRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private InpatientAdmissionServiceImpl service;
    private ClinicalEncounter encounter;
    private MedicalStaff examiningDoctor;
    private MedicalStaff attendingDoctor;
    private Department ward;
    private Icd10Diagnosis pneumonia;
    private HealthRecord healthRecord;

    @BeforeEach
    void setUp() {
        examiningDoctor = MedicalStaff.builder().staffId(DOCTOR_ID).fullName("BS. Trần Minh Khoa").build();
        attendingDoctor = MedicalStaff.builder().staffId(ATTENDING_ID).fullName("BS. Lê Thu Hà").build();
        ward = Department.builder().departmentCode(WARD_CODE).departmentName("Khoa Nội tổng hợp")
                .departmentType("INPATIENT").build();
        pneumonia = Icd10Diagnosis.builder().icd10Code(ICD10_CODE).diseaseNameVi("Viêm phổi").build();
        Patient patient = Patient.builder().patientId(PATIENT_ID).build();
        healthRecord = HealthRecord.builder().recordId(HEALTH_RECORD_ID).patient(patient).status("ACTIVE").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER_ID).patient(patient).healthRecord(healthRecord)
                .doctor(examiningDoctor).status("IN_PROGRESS").isLocked(false)
                .clinicalSymptoms("Ho, sốt 39 độ, khó thở").finalDiagnosis(pneumonia).build();

        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of(DOCTOR_ID));
        when(medicalStaffRepository.getReferenceById(DOCTOR_ID)).thenReturn(examiningDoctor);
        when(medicalStaffRepository.getReferenceById(ATTENDING_ID)).thenReturn(attendingDoctor);
        when(medicalStaffRepository.isActiveDoctorOfDepartment(ATTENDING_ID, WARD_CODE)).thenReturn(true);
        when(encounterRepository.findByIdForUpdate(ENCOUNTER_ID)).thenReturn(Optional.of(encounter));
        when(encounterRepository.findById(ENCOUNTER_ID)).thenReturn(Optional.of(encounter));
        when(departmentRepository.findById(WARD_CODE)).thenReturn(Optional.of(ward));
        when(diagnosisRepository.findById(ICD10_CODE)).thenReturn(Optional.of(pneumonia));
        when(inpatientRepository.findBySourceEncounterId(ENCOUNTER_ID)).thenReturn(Optional.empty());
        when(inpatientRepository.existsByHealthRecordAndStatusIn(eq(HEALTH_RECORD_ID), anyCollection()))
                .thenReturn(false);
        when(inpatientRepository.saveAndFlush(any(InpatientRecord.class))).thenAnswer(call -> call.getArgument(0));
        when(codeGenerator.next("BA")).thenReturn(NEW_ADMISSION_CODE);
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        EncounterAccessPolicy accessPolicy = new EncounterAccessPolicy(medicalStaffRepository, encounterRepository);
        service = new InpatientAdmissionServiceImpl(encounterRepository, inpatientRepository, departmentRepository,
                medicalStaffRepository, diagnosisRepository, paraclinicalOrderRepository, prescriptionRepository,
                transferRepository, accessPolicy, codeGenerator, audit, Clock.fixed(NOW, ZoneOffset.UTC),
                transactionManager);
    }

    // ------------------------------------------------------------------
    // What an admission writes
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Admitting creates the record waiting for a bed, closes the visit and records both changes")
    void admitsPatientFromVisit() {
        Idempotent<AdmissionResponse> admitted = service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        assertThat(admitted.replayed()).isFalse();
        InpatientRecord saved = savedAdmission();
        assertThat(saved.getInpatientId()).isEqualTo(NEW_ADMISSION_CODE);
        assertThat(saved.getStatus()).isEqualTo("INITIALIZED");
        assertThat(saved.getIndicatedAt()).isEqualTo(NOW);
        assertThat(saved.getAdmissionDateTime()).isNull();
        assertThat(saved.getHealthRecord()).isSameAs(healthRecord);
        assertThat(saved.getAdmittingDepartment()).isSameAs(ward);
        assertThat(saved.getAttendingDoctor()).isSameAs(attendingDoctor);
        assertThat(saved.getIcd10Diagnosis()).isSameAs(pneumonia);
        assertThat(saved.getAdmissionDiagnosis()).isEqualTo(DIAGNOSIS);
        assertThat(saved.getSourceEncounterId()).isEqualTo(ENCOUNTER_ID);
        assertThat(saved.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(saved.getRequestFingerprint()).hasSize(64);

        assertThat(encounter.getStatus()).isEqualTo("COMPLETED");
        assertThat(encounter.getIsLocked()).isTrue();
        assertThat(encounter.getCompletionTime()).isEqualTo(NOW);
        assertThat(encounter.getLockedAt()).isEqualTo(NOW);
        assertThat(encounter.getLockedBy()).isSameAs(examiningDoctor);
        assertThat(encounter.getTreatmentConclusion())
                .isEqualTo("Chỉ định nhập viện, bệnh án BA-26-0059, khoa Khoa Nội tổng hợp");
        assertThat(encounter.getDisposition()).isEqualTo("INPATIENT_ADMISSION");

        AdmissionResponse response = admitted.body();
        assertThat(response.inpatientId()).isEqualTo(NEW_ADMISSION_CODE);
        assertThat(response.status()).isEqualTo("INITIALIZED");
        assertThat(response.patientId()).isEqualTo(PATIENT_ID);
        assertThat(response.treatmentDepartmentCode()).isEqualTo(WARD_CODE);
        assertThat(response.attendingDoctor().staffId()).isEqualTo(ATTENDING_ID);
        assertThat(response.icd10().icd10Code()).isEqualTo(ICD10_CODE);
        assertThat(response.sourceEncounter().status()).isEqualTo("COMPLETED");
        assertThat(response.sourceEncounter().completedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("The audit trail holds the states and the codes, never the diagnosis")
    void auditHoldsNoClinicalText() {
        service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        ArgumentCaptor<String> admissionDiff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_ADD), eq(AuditConstants.ENTITY_INPATIENT),
                eq(NEW_ADMISSION_CODE), admissionDiff.capture());
        assertThat(admissionDiff.getValue()).contains("INITIALIZED", WARD_CODE, ATTENDING_ID, ENCOUNTER_ID)
                .doesNotContain("Viêm phổi");
        ArgumentCaptor<String> visitDiff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq(USER_ID), eq(AuditConstants.ACTION_LOCK), eq(AuditConstants.ENTITY_ENCOUNTER),
                eq(ENCOUNTER_ID), visitDiff.capture());
        assertThat(visitDiff.getValue()).contains("IN_PROGRESS", "COMPLETED");
    }

    @Test
    @DisplayName("The code is drawn before the visit is loaded, as drawing it clears the persistence context")
    void codeIsDrawnBeforeTheVisitIsLoaded() {
        service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        InOrder order = inOrder(codeGenerator, encounterRepository);
        order.verify(codeGenerator).next("BA");
        order.verify(encounterRepository).findByIdForUpdate(ENCOUNTER_ID);
    }

    // ------------------------------------------------------------------
    // The visit
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A visit that does not exist is refused with CLI_001")
    void unknownVisit() {
        when(encounterRepository.findByIdForUpdate(ENCOUNTER_ID)).thenReturn(Optional.empty());

        assertRefusedWith("CLI_001");
    }

    @Test
    @DisplayName("Only the doctor examining the visit may admit: another doctor is refused with CLI_004")
    void anotherDoctor() {
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of("NV-26-0099"));

        assertRefusedWith("CLI_004");
    }

    @Test
    @DisplayName("An account without a staff profile is refused with CLI_004")
    void accountWithoutStaffProfile() {
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.empty());

        assertRefusedWith("CLI_004");
    }

    @Test
    @DisplayName("A visit no doctor has called in yet has no examining doctor: CLI_004, not a failure")
    void visitWithoutDoctor() {
        encounter.setDoctor(null);
        encounter.setStatus("WAITING");

        assertRefusedWith("CLI_004");
    }

    @Test
    @DisplayName("A visit that is not in progress, or is already locked, is refused with CLI_006")
    void visitNotInProgress() {
        for (String status : List.of("WAITING", "AWAITING_LAB")) {
            encounter.setStatus(status);
            assertRefusedWith("CLI_006");
        }
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);
        assertRefusedWith("CLI_006");
    }

    @Test
    @DisplayName("A visit without symptoms (CLI_007) or without a final diagnosis (CLI_005) is refused")
    void incompleteExamination() {
        encounter.setClinicalSymptoms("   ");
        assertRefusedWith("CLI_007");

        encounter.setClinicalSymptoms(null);
        assertRefusedWith("CLI_007");

        encounter.setClinicalSymptoms("Ho, sốt 39 độ");
        encounter.setFinalDiagnosis(null);
        assertRefusedWith("CLI_005");
    }

    @Test
    @DisplayName("A paraclinical order still waiting (CLI_008) or a draft prescription (CLI_009) is refused")
    void openWork() {
        when(paraclinicalOrderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(true);
        assertRefusedWith("CLI_008");

        when(paraclinicalOrderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(prescriptionRepository.existsByEncounterAndStatus(ENCOUNTER_ID, ClinicalConstants.PRESCRIPTION_DRAFT))
                .thenReturn(true);
        assertRefusedWith("CLI_009");
    }

    // ------------------------------------------------------------------
    // The admission
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient with a transfer form in effect is refused with TRF_007")
    void issuedTransfer() {
        when(transferRepository.existsByEncounterIdAndStatus(ENCOUNTER_ID, "ISSUED")).thenReturn(true);

        assertRefusedWith("TRF_007");
    }

    @Test
    @DisplayName("A patient with an open inpatient record is refused with INP_001")
    void patientAlreadyAdmitted() {
        when(inpatientRepository.existsByHealthRecordAndStatusIn(eq(HEALTH_RECORD_ID), anyCollection()))
                .thenReturn(true);

        assertRefusedWith("INP_001");
    }

    @Test
    @DisplayName("The open statuses checked are INITIALIZED and UNDER_TREATMENT")
    void openStatusesChecked() {
        service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        verify(inpatientRepository).existsByHealthRecordAndStatusIn(HEALTH_RECORD_ID,
                List.of("INITIALIZED", "UNDER_TREATMENT"));
    }

    @Test
    @DisplayName("A department that is unknown, inactive or not for inpatients is refused with INP_002")
    void invalidTreatmentDepartment() {
        when(departmentRepository.findById(WARD_CODE)).thenReturn(Optional.empty());
        assertRefusedWith("INP_002");

        ward.setIsActive(false);
        when(departmentRepository.findById(WARD_CODE)).thenReturn(Optional.of(ward));
        assertRefusedWith("INP_002");

        ward.setIsActive(true);
        for (String notForInpatients : List.of("OUTPATIENT", "EMERGENCY", "PARACLINICAL")) {
            ward.setDepartmentType(notForInpatients);
            assertRefusedWith("INP_002");
        }
    }

    @Test
    @DisplayName("A doctor who is not active or not in the department cannot be in charge: INP_003")
    void invalidAttendingDoctor() {
        when(medicalStaffRepository.isActiveDoctorOfDepartment(ATTENDING_ID, WARD_CODE)).thenReturn(false);

        assertRefusedWith("INP_003");
    }

    @Test
    @DisplayName("An ICD-10 code that is not in the catalog, or no longer in use, is refused with CLI_003")
    void invalidDiagnosisCode() {
        when(diagnosisRepository.findById(ICD10_CODE)).thenReturn(Optional.empty());
        assertRefusedWith("CLI_003");

        pneumonia.setIsActive(false);
        when(diagnosisRepository.findById(ICD10_CODE)).thenReturn(Optional.of(pneumonia));
        assertRefusedWith("CLI_003");
    }

    @Test
    @DisplayName("A locked health record takes no inpatient record: INP_005")
    void lockedHealthRecord() {
        healthRecord.setStatus("LOCKED");

        assertRefusedWith("INP_005");
    }

    @Test
    @DisplayName("When several things are wrong, the first in the order of the rules is the one answered")
    void earlierRefusalWins() {
        ward.setIsActive(false);
        when(medicalStaffRepository.isActiveDoctorOfDepartment(ATTENDING_ID, WARD_CODE)).thenReturn(false);
        when(diagnosisRepository.findById(ICD10_CODE)).thenReturn(Optional.empty());
        healthRecord.setStatus("LOCKED");

        assertRefusedWith("INP_002");

        ward.setIsActive(true);
        assertRefusedWith("INP_003");

        when(medicalStaffRepository.isActiveDoctorOfDepartment(ATTENDING_ID, WARD_CODE)).thenReturn(true);
        assertRefusedWith("CLI_003");

        when(diagnosisRepository.findById(ICD10_CODE)).thenReturn(Optional.of(pneumonia));
        assertRefusedWith("INP_005");

        when(inpatientRepository.existsByHealthRecordAndStatusIn(eq(HEALTH_RECORD_ID), anyCollection()))
                .thenReturn(true);
        assertRefusedWith("INP_001");

        encounter.setStatus("AWAITING_LAB");
        assertRefusedWith("CLI_006");

        encounter.setDoctor(null);
        assertRefusedWith("CLI_004");
    }

    @Test
    @DisplayName("Every refusal leaves the visit and the records untouched and is recorded with its code")
    void refusalChangesNothingAndIsAudited() {
        when(departmentRepository.findById(WARD_CODE)).thenReturn(Optional.empty());

        assertRefusedWith("INP_002");

        verify(inpatientRepository, never()).saveAndFlush(any());
        assertThat(encounter.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(encounter.getIsLocked()).isFalse();
        assertThat(encounter.getTreatmentConclusion()).isNull();
        assertThat(encounter.getDisposition()).isNull();
        verify(audit, never()).record(any(), any(), any(), any(), anyString());
        ArgumentCaptor<String> reason = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_INPATIENT), eq(ENCOUNTER_ID), reason.capture());
        assertThat(reason.getValue()).contains("INP_002");
    }

    @Test
    @DisplayName("A long visit id in a refusal is cut to what the audit trail takes")
    void longIdInRefusalIsCut() {
        String longId = "PK-" + "9".repeat(200);
        when(encounterRepository.findByIdForUpdate(longId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.admit(longId, validRequest(), KEY, USER_ID))
                .isInstanceOf(AppException.class);

        ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_INPATIENT), target.capture(), anyString());
        assertThat(target.getValue()).hasSizeLessThanOrEqualTo(PiiConstants.MAX_AUDIT_TARGET_ID_LENGTH);
    }

    // ------------------------------------------------------------------
    // The race for an open record
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The unique index for an open record, hit by a racing request, is answered INP_001 and recorded")
    void racingOpenAdmissionIsRefused() {
        when(inpatientRepository.saveAndFlush(any(InpatientRecord.class))).thenThrow(
                new DataIntegrityViolationException("could not execute statement", new SQLException(
                        "ERROR: duplicate key value violates unique constraint \"uq_inpatient_one_open_per_record\"")));

        assertRefusedWith("INP_001");
    }

    @Test
    @DisplayName("Any other integrity violation is a fault: rethrown unchanged and not recorded as a refusal")
    void otherViolationIsRethrown() {
        DataIntegrityViolationException fault = new DataIntegrityViolationException("could not execute statement",
                new SQLException("null value in column \"admission_diagnosis\""));
        when(inpatientRepository.saveAndFlush(any(InpatientRecord.class))).thenThrow(fault);

        assertThatThrownBy(() -> service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID)).isSameAs(fault);
        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }

    // ------------------------------------------------------------------
    // Retries
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A key that is missing or malformed is refused with CLI_011 before anything is read or taken")
    void keyMissingOrMalformed() {
        for (String badKey : new String[]{null, "", "short", "has spaces in this key!", "x".repeat(65)}) {
            assertThatThrownBy(() -> service.admit(ENCOUNTER_ID, validRequest(), badKey, USER_ID))
                    .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_011"));
        }
        verify(codeGenerator, never()).next(anyString());
        verify(encounterRepository, never()).findByIdForUpdate(anyString());
    }

    @Test
    @DisplayName("The same request sent again returns the first record: no code, no lock, no new row, no audit")
    void retriedRequestIsReplayed() {
        givenVisitAlreadyAdmittedWithKey();

        Idempotent<AdmissionResponse> retried = service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        assertThat(retried.replayed()).isTrue();
        assertThat(retried.body().inpatientId()).isEqualTo(NEW_ADMISSION_CODE);
        verify(codeGenerator, never()).next(anyString());
        verify(encounterRepository, never()).findByIdForUpdate(anyString());
        verify(inpatientRepository, never()).saveAndFlush(any());
        verify(audit, never()).record(any(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("The same key with another content is refused with INP_004 and recorded")
    void keyReusedForAnotherRequest() {
        givenVisitAlreadyAdmittedWithKey();
        AdmitPatientRequest otherRequest = new AdmitPatientRequest(WARD_CODE, ATTENDING_ID,
                "Một chẩn đoán hoàn toàn khác", ICD10_CODE);

        assertThatThrownBy(() -> service.admit(ENCOUNTER_ID, otherRequest, KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("INP_004"));
        verify(audit).recordRefusal(eq(USER_ID), eq(AuditConstants.ACTION_ADD),
                eq(AuditConstants.ENTITY_INPATIENT), eq(ENCOUNTER_ID), anyString());
    }

    @Test
    @DisplayName("Another doctor sending the key is refused: a replay never shows a record to a stranger")
    void replayIsForTheExaminingDoctorOnly() {
        givenVisitAlreadyAdmittedWithKey();
        when(medicalStaffRepository.findStaffIdByAccountId(USER_ID)).thenReturn(Optional.of("NV-26-0099"));

        assertRefusedWith("CLI_004");
    }

    @Test
    @DisplayName("Another key on a visit that was admitted is not a retry: the closed visit refuses it with CLI_006")
    void otherKeyOnAdmittedVisit() {
        givenVisitAlreadyAdmittedWithKey();

        assertThatThrownBy(() -> service.admit(ENCOUNTER_ID, validRequest(), "another-key-0123456789", USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo("CLI_006"));
    }

    @Test
    @DisplayName("Two identical requests at once: the second finds the first's record under the lock and rolls back")
    void concurrentRequestIsReplayedAndRolledBack() {
        service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);
        InpatientRecord winner = savedAdmission();
        // not there when first looked up, there once the lock was obtained
        when(inpatientRepository.findBySourceEncounterId(ENCOUNTER_ID))
                .thenReturn(Optional.empty(), Optional.of(winner));

        Idempotent<AdmissionResponse> second = service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);

        assertThat(second.replayed()).isTrue();
        ArgumentCaptor<TransactionStatus> committed = ArgumentCaptor.forClass(TransactionStatus.class);
        verify(transactionManager, atLeastOnce()).commit(committed.capture());
        assertThat(committed.getValue().isRollbackOnly()).isTrue();
        verify(inpatientRepository).saveAndFlush(any(InpatientRecord.class));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static AdmitPatientRequest validRequest() {
        return new AdmitPatientRequest(WARD_CODE, ATTENDING_ID, DIAGNOSIS, ICD10_CODE);
    }

    /** The visit was admitted by an earlier request with {@link #KEY}: the record is found by its source visit. */
    private void givenVisitAlreadyAdmittedWithKey() {
        service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID);
        InpatientRecord first = savedAdmission();
        when(inpatientRepository.findBySourceEncounterId(ENCOUNTER_ID)).thenReturn(Optional.of(first));
        clearInvocations(codeGenerator, audit, inpatientRepository, encounterRepository);
    }

    private InpatientRecord savedAdmission() {
        ArgumentCaptor<InpatientRecord> saved = ArgumentCaptor.forClass(InpatientRecord.class);
        verify(inpatientRepository, atLeastOnce()).saveAndFlush(saved.capture());
        return saved.getValue();
    }

    private void assertRefusedWith(String code) {
        assertThatThrownBy(() -> service.admit(ENCOUNTER_ID, validRequest(), KEY, USER_ID))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
