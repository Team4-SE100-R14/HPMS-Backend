package com.hpms.service.encounter;

import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.repository.transfer.HospitalTransferRepository;
import com.hpms.service.encounter.impl.EncounterSignOffServiceImpl;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterSignOffServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-14T03:00:00Z");
    private static final String ENCOUNTER_ID = "PK-26-0001";
    private static final String USER = "usr_doctor";
    private static final String DOCTOR = "NV-26-0001";
    private static final SignOffRequest CONCLUSION = new SignOffRequest("  Uống thuốc đủ liều  ");

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private ParaclinicalOrderRepository orderRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private HospitalTransferRepository transferRepository;
    @Mock private MedicalStaffRepository staffRepository;
    @Mock private EncounterAccessPolicy accessPolicy;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterSignOffServiceImpl service;
    private ClinicalEncounter encounter;

    @BeforeEach
    void setUp() {
        service = new EncounterSignOffServiceImpl(encounterRepository, orderRepository, prescriptionRepository,
                transferRepository, staffRepository, accessPolicy, audit, Clock.fixed(NOW, ZoneOffset.UTC),
                transactionManager);
        when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER_ID)
                .patient(Patient.builder().patientId("BN-26-0001").build())
                .doctor(MedicalStaff.builder().staffId(DOCTOR).build())
                .chiefComplaint("Đau đầu").clinicalSymptoms("Đau đầu ba ngày, huyết áp cao")
                .finalDiagnosis(Icd10Diagnosis.builder().icd10Code("I10").diseaseNameVi("Tăng huyết áp").build())
                .status("IN_PROGRESS").build();
        when(encounterRepository.findByIdForUpdate(ENCOUNTER_ID)).thenReturn(Optional.of(encounter));
        when(accessPolicy.staffIdOf(USER)).thenReturn(Optional.of(DOCTOR));
        when(accessPolicy.maySignOff(DOCTOR, encounter)).thenReturn(true);
    }

    @Test
    @DisplayName("A complete encounter should be completed and locked, stamped with the clock and audited as LOCK")
    void signsOff() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(staffRepository.getReferenceById(DOCTOR)).thenReturn(MedicalStaff.builder().staffId(DOCTOR).build());

        SignedEncounterResponse response = service.signOff(ENCOUNTER_ID, CONCLUSION, USER);

        assertThat(encounter.getStatus()).isEqualTo("COMPLETED");
        assertThat(encounter.getIsLocked()).isTrue();
        assertThat(encounter.getCompletionTime()).isEqualTo(NOW);
        assertThat(encounter.getLockedAt()).isEqualTo(NOW);
        assertThat(encounter.getLockedBy().getStaffId()).isEqualTo(DOCTOR);
        assertThat(encounter.getTreatmentConclusion()).isEqualTo("Uống thuốc đủ liều");
        assertThat(response.locked()).isTrue();
        assertThat(response.signedByStaffId()).isEqualTo(DOCTOR);
        verify(audit).record(eq(USER), eq("LOCK"), eq("clinical_encounter"), eq(ENCOUNTER_ID), any());
    }

    @Test
    @DisplayName("An encounter without a paraclinical order should be signed off")
    void noOrderIsFine() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(staffRepository.getReferenceById(DOCTOR)).thenReturn(MedicalStaff.builder().staffId(DOCTOR).build());

        assertThat(service.signOff(ENCOUNTER_ID, CONCLUSION, USER).status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("The audit entry should hold states only, never the clinical text")
    void auditHoldsNoClinicalText() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(staffRepository.getReferenceById(DOCTOR)).thenReturn(MedicalStaff.builder().staffId(DOCTOR).build());

        service.signOff(ENCOUNTER_ID, CONCLUSION, USER);

        verify(audit).record(anyString(), anyString(), anyString(), anyString(),
                org.mockito.ArgumentMatchers.argThat(diff -> diff.contains("IN_PROGRESS")
                        && diff.contains("COMPLETED") && !diff.contains("Uống thuốc") && !diff.contains("huyết áp")));
    }

    @Test
    @DisplayName("An unknown encounter should be CLI_001")
    void unknownEncounter() {
        when(encounterRepository.findByIdForUpdate("PK-26-9999")).thenReturn(Optional.empty());

        assertRefused("PK-26-9999", CONCLUSION, ClinicalErrorCode.ENCOUNTER_NOT_FOUND);
        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A doctor who is not the examining doctor should be refused and the refusal audited")
    void notTheExaminingDoctor() {
        when(accessPolicy.maySignOff(DOCTOR, encounter)).thenReturn(false);

        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.DOCTOR_NOT_ASSIGNED);
        verify(audit).recordRefusal(eq(USER), eq("LOCK"), eq("clinical_encounter"), eq(ENCOUNTER_ID),
                contains("NOT_EXAMINING_DOCTOR"));
    }

    @Test
    @DisplayName("Signing off a completed encounter again should be 409, audited and change nothing")
    void alreadyCompleted() {
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);

        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        verify(audit).recordRefusal(eq(USER), eq("LOCK"), eq("clinical_encounter"), eq(ENCOUNTER_ID),
                contains("NOT_IN_PROGRESS"));
        assertThat(encounter.getCompletionTime()).isNull();
    }

    @Test
    @DisplayName("An encounter that is waiting or awaiting lab results should not be signed off")
    void wrongStatus() {
        for (String status : new String[] {"WAITING", "AWAITING_LAB"}) {
            encounter.setStatus(status);
            assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS);
        }
    }

    @Test
    @DisplayName("Missing symptoms should be CLI_007 and not audited")
    void missingSymptoms() {
        encounter.setClinicalSymptoms("  ");

        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.SYMPTOMS_REQUIRED);
        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("A missing ICD-10 diagnosis or conclusion should be CLI_005")
    void missingDiagnosisOrConclusion() {
        assertRefused(ENCOUNTER_ID, new SignOffRequest("   "), ClinicalErrorCode.DIAGNOSIS_REQUIRED);
        assertRefused(ENCOUNTER_ID, new SignOffRequest(null), ClinicalErrorCode.DIAGNOSIS_REQUIRED);
        assertRefused(ENCOUNTER_ID, null, ClinicalErrorCode.DIAGNOSIS_REQUIRED);

        encounter.setFinalDiagnosis(null);
        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.DIAGNOSIS_REQUIRED);
        assertThat(encounter.getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("A paraclinical order that is not completed should block the sign-off")
    void unfinishedOrder() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(true);
        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.PARACLINICAL_NOT_COMPLETED);
        assertThat(encounter.getIsLocked()).isFalse();
    }

    @Test
    @DisplayName("A prescription still being edited should block the sign-off")
    void draftPrescription() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(prescriptionRepository.existsByEncounterAndStatus(ENCOUNTER_ID, "DRAFT")).thenReturn(true);

        assertRefused(ENCOUNTER_ID, CONCLUSION, ClinicalErrorCode.PRESCRIPTION_DRAFT_PENDING);
        assertThat(encounter.getIsLocked()).isFalse();
    }

    @Test
    @DisplayName("Signing off with a stale expected final ICD-10 code should be refused with CLI_013 and audited")
    void staleDiagnosisRefused() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        // Another tab changed the stored diagnosis from I10 to I11 before this tab signed off
        encounter.setFinalDiagnosis(Icd10Diagnosis.builder().icd10Code("I11").diseaseNameVi("Bệnh tim tăng huyết áp").build());

        assertRefused(ENCOUNTER_ID, new SignOffRequest("Uống thuốc đủ liều", null, "I10"),
                ClinicalErrorCode.ENCOUNTER_STALE_DIAGNOSIS);

        assertThat(encounter.getIsLocked()).isFalse();
        assertThat(encounter.getStatus()).isEqualTo("IN_PROGRESS");
        verify(audit).recordRefusal(eq(USER), eq("LOCK"), eq("clinical_encounter"), eq(ENCOUNTER_ID),
                contains("STALE_DIAGNOSIS"));
    }

    @Test
    @DisplayName("Signing off with a matching expected final ICD-10 code should succeed")
    void matchingExpectedDiagnosisSucceeds() {
        when(orderRepository.existsUnfinishedByEncounterId(ENCOUNTER_ID)).thenReturn(false);
        when(staffRepository.getReferenceById(DOCTOR)).thenReturn(MedicalStaff.builder().staffId(DOCTOR).build());

        SignedEncounterResponse response = service.signOff(ENCOUNTER_ID,
                new SignOffRequest("Uống thuốc đủ liều", null, " I10 "), USER);

        assertThat(response.locked()).isTrue();
        assertThat(encounter.getStatus()).isEqualTo("COMPLETED");
    }

    private void assertRefused(String encounterId, SignOffRequest request, ClinicalErrorCode expected) {
        assertThatThrownBy(() -> service.signOff(encounterId, request, USER))
                .isInstanceOfSatisfying(AppException.class,
                        e -> assertThat(e.getCode()).isEqualTo(expected.code()));
    }
}
