package com.hpms.service.encounter.impl;

import com.hpms.dto.request.encounter.SaveExaminationRequest;
import com.hpms.dto.response.encounter.ExaminationResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.entity.patient.Patient;
import com.hpms.enums.EncounterDiagnosisStage;
import com.hpms.exception.AppException;
import com.hpms.exception.ClinicalErrorCode;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.consultation.Icd10DiagnosisRepository;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiProtector;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EncounterExaminationServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-11-27T03:20:00Z");
    private static final Instant STARTED = Instant.parse("2026-11-27T02:15:42Z");
    private static final String ENCOUNTER = "PK-26-0128";

    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private EncounterDiagnosisRepository encounterDiagnosisRepository;
    @Mock private Icd10DiagnosisRepository icd10Repository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private EncounterExaminationServiceImpl service;
    private PiiProtector protector;
    private ClinicalEncounter encounter;
    private Icd10Diagnosis j06;
    private Icd10Diagnosis j18;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
        Patient patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An")
                .dateOfBirth(LocalDate.of(1985, 8, 15)).gender("MALE")
                .citizenId(protector.encrypt("079085000123"))
                .phoneNumber(protector.encrypt("0901234567"))
                .healthInsuranceNumber(protector.encrypt("DN4791234567890"))
                .emergencyContactName("Nguyễn Thị Bình")
                .emergencyContactPhone(protector.encrypt("0912345999"))
                .build();
        MedicalStaff doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Phan Huỳnh Hùng").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER).patient(patient).doctor(doctor)
                .department(Department.builder().departmentCode("DEP_OUTPATIENT").build())
                .chiefComplaint("Sốt cao liên tục 3 ngày").queueNumber(3).startedAt(STARTED)
                .status("IN_PROGRESS").isLocked(false).build();
        j06 = Icd10Diagnosis.builder().icd10Code("J06").diseaseNameVi("Nhiễm trùng đường hô hấp trên cấp")
                .isActive(true).build();
        j18 = Icd10Diagnosis.builder().icd10Code("J18").diseaseNameVi("Viêm phổi, tác nhân không xác định")
                .isActive(true).build();

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(encounterRepository.findByIdForUpdate(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(icd10Repository.findById("J06")).thenReturn(Optional.of(j06));
        when(icd10Repository.findById("J18")).thenReturn(Optional.of(j18));
        when(icd10Repository.getReferenceById("J06")).thenReturn(j06);
        when(icd10Repository.getReferenceById("J18")).thenReturn(j18);
        when(encounterDiagnosisRepository.findByEncounterIdWithDiagnosis(ENCOUNTER)).thenReturn(List.of());
        when(transactionManager.getTransaction(org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> new SimpleTransactionStatus());

        service = new EncounterExaminationServiceImpl(encounterRepository, encounterDiagnosisRepository, icd10Repository,
                new EncounterAccessPolicy(medicalStaffRepository, encounterRepository), audit, protector,
                Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static SaveExaminationRequest request(String chief, String symptoms, String preliminary, String fin) {
        return new SaveExaminationRequest(chief, symptoms, preliminary, fin);
    }

    private void assertSaveRefusedWith(String code, SaveExaminationRequest request) {
        assertThatThrownBy(() -> service.save(caller, ENCOUNTER, request))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void assertReadRefusedWith(String code) {
        assertThatThrownBy(() -> service.read(caller, ENCOUNTER))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The doctor reads the patient, the visit and the draft: editable while in progress, nothing saved yet is null")
    void readsTheDraft() {
        ExaminationResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(response.status()).isEqualTo("IN_PROGRESS");
        assertThat(response.editable()).isTrue();
        assertThat(response.patient().patientId()).isEqualTo("BN-26-0001");
        assertThat(response.patient().fullName()).isEqualTo("Nguyễn Văn An");
        assertThat(response.patient().age()).isEqualTo(41);
        assertThat(response.patient().gender()).isEqualTo("MALE");
        assertThat(response.patient().citizenIdMasked()).isEqualTo("079xxxxxx123");
        assertThat(response.patient().phoneNumberMasked()).isEqualTo("090xxxx567");
        assertThat(response.patient().healthInsuranceNumber()).isEqualTo("DN4791234567890");
        assertThat(response.patient().emergencyContactName()).isEqualTo("Nguyễn Thị Bình");
        assertThat(response.patient().emergencyContactPhoneMasked()).isEqualTo("091xxxx999");
        assertThat(response.queueNumber()).isEqualTo(3);
        assertThat(response.departmentCode()).isEqualTo("DEP_OUTPATIENT");
        assertThat(response.startedAt()).isEqualTo(STARTED);
        assertThat(response.chiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
        assertThat(response.clinicalSymptoms()).isNull();
        assertThat(response.preliminaryDiagnosis()).isNull();
        assertThat(response.finalDiagnosis()).isNull();
        assertThat(response.savedAt()).isNull();
    }

    @Test
    @DisplayName("What was saved is read back, the diagnoses with the names of the catalog")
    void readsWhatWasSaved() {
        encounter.setClinicalSymptoms("Sốt cao, ho nhiều có đờm");
        encounter.setPreliminaryDiagnosis(j06);
        encounter.setFinalDiagnosis(j18);

        ExaminationResponse response = service.read(caller, ENCOUNTER);

        assertThat(response.clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(response.preliminaryDiagnosis().icd10Code()).isEqualTo("J06");
        assertThat(response.preliminaryDiagnosis().diseaseName()).isEqualTo("Nhiễm trùng đường hô hấp trên cấp");
        assertThat(response.finalDiagnosis().icd10Code()).isEqualTo("J18");
        assertThat(response.finalDiagnosis().diseaseName()).isEqualTo("Viêm phổi, tác nhân không xác định");
    }

    @Test
    @DisplayName("A visit waiting for results is read but not editable; a signed visit is read by its doctor, never editable")
    void editableFollowsTheStatus() {
        encounter.setStatus("AWAITING_LAB");
        ExaminationResponse awaiting = service.read(caller, ENCOUNTER);
        assertThat(awaiting.status()).isEqualTo("AWAITING_LAB");
        assertThat(awaiting.editable()).isFalse();

        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);
        ExaminationResponse signed = service.read(caller, ENCOUNTER);
        assertThat(signed.status()).isEqualTo("COMPLETED");
        encounter.setClosureNote("AUTO_LOCKED_24H_INACTIVITY");
        assertThat(ExaminationResponse.from(encounter, false, LocalDate.of(2026, 12, 16), null,
                "079xxxxxx123", "090xxxx567", "DN4791234567890", "Nguyễn Thị Bình", "091xxxx999").status())
                .isEqualTo("AUTO_LOCKED");
        assertThat(signed.editable()).isFalse();
    }

    @Test
    @DisplayName("Optional citizenId and healthInsuranceNumber stay null when unset; unreadable BHYT ciphertext fails closed")
    void optionalIdentityFieldsAndCorruptInsurance() {
        encounter.getPatient().setCitizenId(null);
        encounter.getPatient().setHealthInsuranceNumber(null);

        ExaminationResponse response = service.read(caller, ENCOUNTER);
        assertThat(response.patient().citizenIdMasked()).isNull();
        assertThat(response.patient().phoneNumberMasked()).isEqualTo("090xxxx567");
        assertThat(response.patient().healthInsuranceNumber()).isNull();

        encounter.getPatient().setHealthInsuranceNumber("not-a-valid-ciphertext");
        assertReadRefusedWith("PAT_008");
    }

    @Test
    @DisplayName("Another doctor, a visit still waiting and an account with no staff profile cannot read it")
    void readRefusals() {
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertReadRefusedWith("CLI_004");

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0002").build());
        encounter.setStatus("WAITING");
        assertReadRefusedWith("CLI_004");

        when(encounterRepository.findById(ENCOUNTER)).thenReturn(Optional.empty());
        assertReadRefusedWith("CLI_001");

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.empty());
        assertReadRefusedWith("ENC_009");
    }

    @Test
    @DisplayName("Every read is recorded, and a refused read is recorded with its reason")
    void readIsAudited() {
        service.read(caller, ENCOUNTER);

        verify(audit).record(eq("usr_doctor"), eq("VIEW"), eq("clinical_encounter"), eq(ENCOUNTER), anyString());

        encounter.setStatus("WAITING");
        assertReadRefusedWith("CLI_004");
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("VIEW"), eq("clinical_encounter"), eq(ENCOUNTER),
                diff.capture());
        assertThat(diff.getValue()).contains("CLI_004");
    }

    // ------------------------------------------------------------------
    // Saving
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A save stores the reason, the symptoms and both diagnoses, and answers with them and the time of the save")
    void savesEverything() {
        ExaminationResponse response = service.save(caller, ENCOUNTER,
                request("Sốt cao, ho 3 ngày", "Sốt cao, ho nhiều có đờm", "J06", "J18"));

        assertThat(encounter.getChiefComplaint()).isEqualTo("Sốt cao, ho 3 ngày");
        assertThat(encounter.getClinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(encounter.getPreliminaryDiagnosis()).isSameAs(j06);
        assertThat(encounter.getFinalDiagnosis()).isSameAs(j18);
        assertThat(response.chiefComplaint()).isEqualTo("Sốt cao, ho 3 ngày");
        assertThat(response.clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(response.preliminaryDiagnosis().diseaseName()).isEqualTo("Nhiễm trùng đường hô hấp trên cấp");
        assertThat(response.finalDiagnosis().icd10Code()).isEqualTo("J18");
        assertThat(response.editable()).isTrue();
        assertThat(response.savedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("A save never changes the status of the visit, nor its doctor or its start")
    void statusIsNotChanged() {
        service.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều", "J06", null));

        assertThat(encounter.getStatus()).isEqualTo("IN_PROGRESS");
        assertThat(encounter.getIsLocked()).isFalse();
        assertThat(encounter.getDoctor().getStaffId()).isEqualTo("NV-26-0002");
        assertThat(encounter.getStartedAt()).isEqualTo(STARTED);
    }

    @Test
    @DisplayName("A field that is not sent is left as it is")
    void notSentIsKept() {
        encounter.setClinicalSymptoms("Triệu chứng cũ rất rõ");
        encounter.setPreliminaryDiagnosis(j06);

        service.save(caller, ENCOUNTER, request(null, null, null, "J18"));

        assertThat(encounter.getChiefComplaint()).isEqualTo("Sốt cao liên tục 3 ngày");
        assertThat(encounter.getClinicalSymptoms()).isEqualTo("Triệu chứng cũ rất rõ");
        assertThat(encounter.getPreliminaryDiagnosis()).isSameAs(j06);
        assertThat(encounter.getFinalDiagnosis()).isSameAs(j18);
    }

    @Test
    @DisplayName("The name of a diagnosis comes from the catalog; a code in lower case with spaces is the same code")
    void codeIsNormalised() {
        ExaminationResponse response = service.save(caller, ENCOUNTER, request(null, null, "  j06 ", null));

        assertThat(response.preliminaryDiagnosis().icd10Code()).isEqualTo("J06");
        assertThat(response.preliminaryDiagnosis().diseaseName()).isEqualTo("Nhiễm trùng đường hô hấp trên cấp");
    }

    @Test
    @DisplayName("An empty text clears the symptoms or a diagnosis; the edges of the text are trimmed")
    void emptyClearsAndEdgesAreTrimmed() {
        encounter.setClinicalSymptoms("Triệu chứng cũ rất rõ");
        encounter.setPreliminaryDiagnosis(j06);
        encounter.setFinalDiagnosis(j18);

        service.save(caller, ENCOUNTER, request(null, "   ", "", ""));
        assertThat(encounter.getClinicalSymptoms()).isNull();
        assertThat(encounter.getPreliminaryDiagnosis()).isNull();
        assertThat(encounter.getFinalDiagnosis()).isNull();

        service.save(caller, ENCOUNTER, request("  Đau bụng nhiều  ", "  Đau bụng âm ỉ  ", null, null));
        assertThat(encounter.getChiefComplaint()).isEqualTo("Đau bụng nhiều");
        assertThat(encounter.getClinicalSymptoms()).isEqualTo("Đau bụng âm ỉ");
    }

    @Test
    @DisplayName("A code that is not in the catalog, or is out of use, is refused with CLI_003 before the visit is locked")
    void codeNotInTheCatalog() {
        assertSaveRefusedWith("CLI_003", request(null, null, "J99", null));
        j18.setIsActive(false);
        assertSaveRefusedWith("CLI_003", request(null, null, null, "J18"));
        // a disease typed as a name is not a code of the catalog either
        assertSaveRefusedWith("CLI_003", request(null, null, "Viêm phổi", null));

        verify(encounterRepository, never()).findByIdForUpdate(anyString());
        assertThat(encounter.getFinalDiagnosis()).isNull();
    }

    @Test
    @DisplayName("The lengths of the reason (3 to 255) and of the symptoms (5 to 2000) are enforced; at least one field is needed")
    void lengthsAndAtLeastOneField() {
        assertSaveRefusedWith("SYS_006", request("ab", null, null, null));
        assertSaveRefusedWith("SYS_006", request("   ", null, null, null));
        assertSaveRefusedWith("SYS_006", request("a".repeat(256), null, null, null));
        assertSaveRefusedWith("SYS_006", request(null, "ho", null, null));
        assertSaveRefusedWith("SYS_006", request(null, "a".repeat(2001), null, null));
        assertSaveRefusedWith("SYS_006", request(null, null, null, null));
        assertThatThrownBy(() -> service.save(caller, ENCOUNTER, null)).isInstanceOf(AppException.class);

        // the edges of the range are accepted
        service.save(caller, ENCOUNTER, request("abc", "a".repeat(5), null, null));
        service.save(caller, ENCOUNTER, request("a".repeat(255), "a".repeat(2000), null, null));
        verify(encounterRepository, never()).findByIdForUpdate(eq("PK-404"));
    }

    @Test
    @DisplayName("Nothing is locked or read for a request that fails its own rules")
    void invalidRequestTouchesNothing() {
        assertSaveRefusedWith("SYS_006", request(null, "ho", null, null));

        verifyNoInteractions(audit);
        verify(encounterRepository, never()).findByIdForUpdate(anyString());
    }

    // ------------------------------------------------------------------
    // Who and when
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The visit is locked for the save with the lock the sign-off takes")
    void locksTheVisit() {
        service.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều", null, null));

        verify(encounterRepository).findByIdForUpdate(ENCOUNTER);
    }

    @Test
    @DisplayName("Another doctor, a signed visit and a visit awaiting results are each refused with their own code")
    void saveRefusals() {
        SaveExaminationRequest request = request(null, "Sốt cao, ho nhiều", null, null);

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertSaveRefusedWith("CLI_004", request);

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0002").build());
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);
        assertSaveRefusedWith("CLI_002", request);

        encounter.setStatus("AWAITING_LAB");
        encounter.setIsLocked(false);
        assertSaveRefusedWith("CLI_006", request);

        encounter.setStatus("WAITING");
        encounter.setDoctor(null);
        assertSaveRefusedWith("CLI_004", request);

        assertThat(encounter.getClinicalSymptoms()).isNull();
    }

    @Test
    @DisplayName("The refusal for a visit that is not in progress uses the centralized error code message")
    void notInProgressMessage() {
        encounter.setStatus("AWAITING_LAB");

        assertThatThrownBy(() -> service.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều", null, null)))
                .isInstanceOfSatisfying(AppException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS.code());
                    assertThat(e.getMessage()).isEqualTo(ClinicalErrorCode.ENCOUNTER_NOT_IN_PROGRESS.message())
                            .doesNotContain("ký duyệt");
                });
    }

    @Test
    @DisplayName("No visit, and an account with no staff profile, are refused with CLI_001 and ENC_009")
    void noVisitAndNoStaffProfile() {
        when(encounterRepository.findByIdForUpdate(ENCOUNTER)).thenReturn(Optional.empty());
        assertSaveRefusedWith("CLI_001", request(null, "Sốt cao, ho nhiều", null, null));

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.empty());
        assertSaveRefusedWith("ENC_009", request(null, "Sốt cao, ho nhiều", null, null));
    }

    // ------------------------------------------------------------------
    // Audit
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A change is recorded with the codes before and after and the lengths of the texts, never the texts")
    void changeIsAuditedWithoutTheText() {
        encounter.setPreliminaryDiagnosis(j06);

        service.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J18", null));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("clinical_encounter"), eq(ENCOUNTER), diff.capture());
        assertThat(diff.getValue())
                .contains("preliminaryIcd10Code").contains("J06").contains("J18")
                .contains("clinicalSymptomsLength")
                .doesNotContain("Sốt cao").doesNotContain("đờm").doesNotContain("Viêm phổi");
    }

    @Test
    @DisplayName("Saving what is already saved changes nothing and records nothing")
    void sameContentRecordsNothing() {
        service.save(caller, ENCOUNTER, request(null, "Sốt cao, ho nhiều có đờm", "J06", "J18"));
        org.mockito.Mockito.clearInvocations(audit);

        ExaminationResponse again = service.save(caller, ENCOUNTER,
                request("Sốt cao liên tục 3 ngày", "Sốt cao, ho nhiều có đờm", "J06", "J18"));

        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        assertThat(again.clinicalSymptoms()).isEqualTo("Sốt cao, ho nhiều có đờm");
        assertThat(again.savedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("A refused save is recorded with its reason after the transaction, and changes nothing")
    void refusalIsAudited() {
        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);

        assertSaveRefusedWith("CLI_002", request(null, "Sốt cao, ho nhiều", null, null));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).recordRefusal(eq("usr_doctor"), eq("UPDATE"), eq("clinical_encounter"), eq(ENCOUNTER),
                diff.capture());
        assertThat(diff.getValue()).contains("CLI_002");
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("Saves primary and multiple secondary ICD-10 diagnoses for both PRELIMINARY and FINAL stages")
    void savesMultipleDiagnosesForBothStages() {
        Icd10Diagnosis i10 = Icd10Diagnosis.builder().icd10Code("I10").diseaseNameVi("Tăng huyết áp vô căn")
                .isActive(true).build();
        Icd10Diagnosis e11 = Icd10Diagnosis.builder().icd10Code("E11").diseaseNameVi("Đái tháo đường typ 2")
                .isActive(true).build();
        when(icd10Repository.findById("I10")).thenReturn(Optional.of(i10));
        when(icd10Repository.findById("E11")).thenReturn(Optional.of(e11));

        when(encounterDiagnosisRepository.findByEncounterIdWithDiagnosis(ENCOUNTER))
                .thenReturn(List.of())
                .thenReturn(List.of(
                        EncounterDiagnosis.builder().encounterId(ENCOUNTER)
                                .diagnosisStage(EncounterDiagnosisStage.PRELIMINARY.name())
                                .icd10Code("J06").isPrimary(true).displayOrder(0).diagnosis(j06).build(),
                        EncounterDiagnosis.builder().encounterId(ENCOUNTER)
                                .diagnosisStage(EncounterDiagnosisStage.PRELIMINARY.name())
                                .icd10Code("I10").isPrimary(false).displayOrder(1).diagnosis(i10).build(),
                        EncounterDiagnosis.builder().encounterId(ENCOUNTER)
                                .diagnosisStage(EncounterDiagnosisStage.FINAL.name())
                                .icd10Code("J18").isPrimary(true).displayOrder(0).diagnosis(j18).build(),
                        EncounterDiagnosis.builder().encounterId(ENCOUNTER)
                                .diagnosisStage(EncounterDiagnosisStage.FINAL.name())
                                .icd10Code("I10").isPrimary(false).displayOrder(1).diagnosis(i10).build(),
                        EncounterDiagnosis.builder().encounterId(ENCOUNTER)
                                .diagnosisStage(EncounterDiagnosisStage.FINAL.name())
                                .icd10Code("E11").isPrimary(false).displayOrder(2).diagnosis(e11).build()
                ));

        SaveExaminationRequest req = new SaveExaminationRequest(
                null, null, "J06", "J18", List.of("i10", "J06"), List.of("I10", "e11", "I10"));
        ExaminationResponse saved = service.save(caller, ENCOUNTER, req);

        assertThat(saved.preliminaryDiagnosis().icd10Code()).isEqualTo("J06");
        assertThat(saved.secondaryPreliminaryDiagnoses())
                .extracting(ExaminationResponse.Diagnosis::icd10Code)
                .containsExactly("I10");
        assertThat(saved.finalDiagnosis().icd10Code()).isEqualTo("J18");
        assertThat(saved.secondaryFinalDiagnoses())
                .extracting(ExaminationResponse.Diagnosis::icd10Code)
                .containsExactly("I10", "E11");

        // Rejects secondary diagnoses when no primary diagnosis is selected for that stage
        assertSaveRefusedWith("SYS_006", new SaveExaminationRequest(
                null, null, "", null, List.of("I10"), null));
    }
}
