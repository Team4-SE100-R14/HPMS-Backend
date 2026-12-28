package com.hpms.service.patient.impl;

import com.hpms.dto.response.patient.PatientEncounterDetailResponse;
import com.hpms.dto.response.patient.PatientEncounterSummaryResponse;
import com.hpms.entity.auth.Department;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.consultation.EncounterDiagnosis;
import com.hpms.entity.consultation.Icd10Diagnosis;
import com.hpms.enums.EncounterDiagnosisStage;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.exception.AppException;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.EncounterDiagnosisRepository;
import com.hpms.repository.consultation.PatientEncounterRow;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.patient.PortalPatientResolver;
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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientEncounterPortalServiceImplTest {

    private static final String ENCOUNTER = "PK-26-0128";

    @Mock private PatientRepository patientRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private EncounterDiagnosisRepository encounterDiagnosisRepository;
    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private PrescriptionDetailRepository prescriptionDetailRepository;
    @Mock private ParaclinicalOrderDetailRepository resultRepository;
    @Mock private MediaAttachmentRepository attachmentRepository;
    @Mock private AccountAuditRecorder audit;

    private PatientEncounterPortalServiceImpl service;
    private Patient patient;
    private ClinicalEncounter encounter;

    @BeforeEach
    void setUp() {
        patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An").build();
        when(patientRepository.findByUser_UserId("usr_patient")).thenReturn(Optional.of(patient));

        MedicalStaff doctor = MedicalStaff.builder().staffId("NV-26-0001").fullName("Phan Huỳnh Hùng")
                .department(Department.builder().departmentCode("DEP_CARDIO").departmentName("Khoa Tim mạch").build())
                .build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER).patient(patient).doctor(doctor)
                .examDateTime(Instant.parse("2026-09-28T03:00:00Z"))
                .completionTime(Instant.parse("2026-09-28T04:00:00Z")).status("COMPLETED").isLocked(true)
                .finalDiagnosis(Icd10Diagnosis.builder().icd10Code("I10")
                        .diseaseNameVi("Bệnh tăng huyết áp vô căn (nguyên phát)").build())
                .treatmentConclusion("Bệnh nhân tuân thủ phác đồ thuốc, tái khám sau 30 ngày.").build();
        when(encounterRepository.findWithDoctorAndDiagnosisById(ENCOUNTER)).thenReturn(Optional.of(encounter));

        when(encounterDiagnosisRepository.findByEncounterIdAndStageWithDiagnosis(
                ENCOUNTER, EncounterDiagnosisStage.FINAL.name())).thenReturn(List.of());

        service = new PatientEncounterPortalServiceImpl(new PortalPatientResolver(patientRepository, audit),
                encounterRepository, encounterDiagnosisRepository, prescriptionRepository,
                prescriptionDetailRepository, resultRepository, attachmentRepository, audit);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private Prescription prescription(String id, String code, String instructions) {
        return Prescription.builder().prescriptionId(id).prescriptionCode(code).encounter(encounter)
                .doctorInstructions(instructions).status("LOCKED")
                .prescribedDateTime(Instant.parse("2026-09-28T03:30:00Z")).build();
    }

    // ---------------- the list ----------------

    @Test
    @DisplayName("The list has the completed visits of the account's patient, dated by the hospital's day, "
            + "and the visit is recorded in the audit")
    void list() {
        when(encounterRepository.findPatientEncounters(eq("BN-26-0001"), eq("COMPLETED"), any())).thenReturn(
                new PageImpl<>(List.of(
                        new PatientEncounterRow(ENCOUNTER, Instant.parse("2026-09-28T18:30:00Z"), "Phan Huỳnh Hùng",
                                "Khoa Tim mạch", "I10", "Bệnh tăng huyết áp vô căn (nguyên phát)", null),
                        new PatientEncounterRow("PK-26-0100", Instant.parse("2026-08-01T03:00:00Z"), null, null,
                                null, null, "AUTO_LOCKED_24H_INACTIVITY")),
                        PageRequest.of(0, 10), 2));

        Page<PatientEncounterSummaryResponse> page = service.listCompletedEncounters("usr_patient", null, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(2);
        PatientEncounterSummaryResponse first = page.getContent().get(0);
        assertThat(first.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(first.examDate()).isEqualTo(LocalDate.of(2026, 9, 29));
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(first.doctorName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(first.departmentName()).isEqualTo("Khoa Tim mạch");
        assertThat(first.diagnosis().icd10Code()).isEqualTo("I10");
        PatientEncounterSummaryResponse second = page.getContent().get(1);
        assertThat(second.status()).isEqualTo("AUTO_LOCKED");
        assertThat(second.doctorName()).isNull();
        assertThat(second.diagnosis()).isNull();

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("encounters", "count");
    }

    @Test
    @DisplayName("Asking for another patient's list is refused with PAT_013 and nothing is read")
    void listOfAnotherPatient() {
        assertRefusedWith(() -> service.listCompletedEncounters("usr_patient", "BN-26-0002", PageRequest.of(0, 10)), "PAT_013");

        verifyNoInteractions(encounterRepository);
        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0002"),
                anyString());
    }

    @Test
    @DisplayName("An account that belongs to no patient is refused with PAT_014")
    void listOfAnOrphanAccount() {
        assertRefusedWith(() -> service.listCompletedEncounters("usr_orphan", null, PageRequest.of(0, 10)), "PAT_014");

        verifyNoInteractions(encounterRepository);
    }

    // ---------------------------------------- the detail ----------------------------------------

    @Test
    @DisplayName("The detail has the doctor and the department, the diagnosis, and the conclusion apart from the "
            + "instructions")
    void detailHeader() {
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED"))
                .thenReturn(List.of(prescription("P1", "DT-26-0001", "Hạn chế ăn mặn.")));

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.encounterId()).isEqualTo(ENCOUNTER);
        assertThat(detail.examDate()).isEqualTo(LocalDate.of(2026, 9, 28));
        assertThat(detail.completedAt()).isEqualTo(Instant.parse("2026-09-28T04:00:00Z"));
        assertThat(detail.status()).isEqualTo("COMPLETED");
        assertThat(detail.doctor().fullName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(detail.doctor().departmentName()).isEqualTo("Khoa Tim mạch");
        assertThat(detail.diagnosis().icd10Code()).isEqualTo("I10");
        assertThat(detail.diagnosis().diseaseName()).isEqualTo("Bệnh tăng huyết áp vô căn (nguyên phát)");
        assertThat(detail.conclusion()).isEqualTo("Bệnh nhân tuân thủ phác đồ thuốc, tái khám sau 30 ngày.");
        assertThat(detail.doctorInstructions()).isEqualTo("Hạn chế ăn mặn.");
    }

    @Test
    @DisplayName("Detail prefers encounter's own department over doctor's current department and startedAt over examDateTime (PT-04, PT-05)")
    void detailUsesHistoricalDepartmentAndStartedAt() {
        encounter.setDepartment(Department.builder().departmentCode("DEP_INTERNAL").departmentName("Khoa Nội tổng hợp").build());
        encounter.setStartedAt(Instant.parse("2026-09-29T02:00:00Z"));
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of());

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.doctor().departmentName()).isEqualTo("Khoa Nội tổng hợp");
        assertThat(detail.examDate()).isEqualTo(LocalDate.of(2026, 9, 29));
    }

    @Test
    @DisplayName("The instructions of several prescriptions are joined one per line, each once; blank ones are left out")
    void instructionsOfSeveralPrescriptions() {
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of(
                prescription("P1", "DT-1", "Hạn chế ăn mặn."), prescription("P2", "DT-2", " Hạn chế ăn mặn. "),
                prescription("P3", "DT-3", "Tái khám sau 30 ngày."), prescription("P4", "DT-4", "  "),
                prescription("P5", "DT-5", null)));

        assertThat(service.getCompletedEncounter("usr_patient", null, ENCOUNTER).doctorInstructions())
                .isEqualTo("Hạn chế ăn mặn.\nTái khám sau 30 ngày.");
    }

    @Test
    @DisplayName("A visit without a prescription has no instructions, and no medicine is looked up")
    void noPrescription() {
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of());

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.doctorInstructions()).isNull();
        assertThat(detail.prescriptions()).isEmpty();
        verify(prescriptionDetailRepository, never()).findByPrescriptionIds(anyList());
    }

    @Test
    @DisplayName("The prescriptions that stand are listed with their medicines: name, strength, quantity and unit, "
            + "frequency, how to take it")
    void prescriptions() {
        Prescription current = prescription("P1", "DT-26-0001", "Hạn chế ăn mặn.");
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of(current));
        Medication amlodipine = Medication.builder().medicationId("M1").commercialName("Amlodipine")
                .activeIngredient("Amlodipine besylate").dosageStrength("5mg").unitOfMeasure("Viên")
                .administrationRoute("ORAL").build();
        when(prescriptionDetailRepository.findByPrescriptionIds(List.of("P1"))).thenReturn(List.of(
                PrescriptionDetail.builder().detailId("D1").prescription(current).medication(amlodipine).quantity(30)
                        .usageFrequency("1 viên/ngày").dosageInstructions("Uống vào buổi sáng sau ăn")
                        .administrationRoute(null).durationDays(30).build()));

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.prescriptions()).hasSize(1);
        PatientEncounterDetailResponse.Prescription prescription = detail.prescriptions().get(0);
        assertThat(prescription.prescriptionCode()).isEqualTo("DT-26-0001");
        assertThat(prescription.prescribedAt()).isEqualTo(Instant.parse("2026-09-28T03:30:00Z"));
        PatientEncounterDetailResponse.Medicine medicine = prescription.medicines().get(0);
        assertThat(medicine.medicationName()).isEqualTo("Amlodipine");
        assertThat(medicine.activeIngredient()).isEqualTo("Amlodipine besylate");
        assertThat(medicine.strength()).isEqualTo("5mg");
        assertThat(medicine.quantity()).isEqualTo(30);
        assertThat(medicine.unit()).isEqualTo("Viên");
        assertThat(medicine.usageFrequency()).isEqualTo("1 viên/ngày");
        assertThat(medicine.dosageInstructions()).isEqualTo("Uống vào buổi sáng sau ăn");
        // the route of the line is empty, so the one of the medicine is shown
        assertThat(medicine.administrationRoute()).isEqualTo("ORAL");
        assertThat(medicine.durationDays()).isEqualTo(30);
    }

    @Test
    @DisplayName("Each completed paraclinical service is a result with its files described by name, type and size, "
            + "and no stored path")
    void paraclinicalResults() {
        ParaclinicalOrderDetail xray = ParaclinicalOrderDetail.builder().detailId("CT1").serviceType("IMAGING")
                .service(ParaclinicalService.builder().serviceCode("CDHA-XQ-NGUC").serviceName("X-Quang ngực thẳng")
                        .serviceType("IMAGING").build())
                .qualitativeConclusion("Không thấy tổn thương").detailStatus("COMPLETED")
                .completedTime(Instant.parse("2026-09-28T03:45:00Z")).build();
        ParaclinicalOrderDetail blood = ParaclinicalOrderDetail.builder().detailId("CT2").serviceType("LABORATORY")
                .service(ParaclinicalService.builder().serviceCode("XN-DUONGHUYET").serviceName("Đường huyết")
                        .serviceType("LABORATORY").build())
                .quantitativeResult("5.4 mmol/L").detailStatus("COMPLETED")
                .completedTime(Instant.parse("2026-09-28T03:50:00Z")).build();
        when(resultRepository.findResultsByEncounterIdAndStatus(ENCOUNTER, "COMPLETED")).thenReturn(List.of(xray, blood));
        when(attachmentRepository.findByDetailIds(List.of("CT1", "CT2"))).thenReturn(List.of(
                MediaAttachment.builder().attachmentId("ATT1").orderDetail(xray).originalFileName("xquang.pdf")
                        .storedFileName("secret-name.pdf").filePath("clinical/secret/key.pdf")
                        .mimeType("application/pdf").fileSizeBytes(20480L).build()));

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.paraclinicalResults()).hasSize(2);
        PatientEncounterDetailResponse.ParaclinicalResult first = detail.paraclinicalResults().get(0);
        assertThat(first.serviceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(first.serviceType()).isEqualTo("IMAGING");
        assertThat(first.qualitativeConclusion()).isEqualTo("Không thấy tổn thương");
        assertThat(first.attachments()).hasSize(1);
        PatientEncounterDetailResponse.Attachment file = first.attachments().get(0);
        assertThat(file.attachmentId()).isEqualTo("ATT1");
        assertThat(file.fileName()).isEqualTo("xquang.pdf");
        assertThat(file.mimeType()).isEqualTo("application/pdf");
        assertThat(file.sizeBytes()).isEqualTo(20480L);
        PatientEncounterDetailResponse.ParaclinicalResult second = detail.paraclinicalResults().get(1);
        assertThat(second.quantitativeResult()).isEqualTo("5.4 mmol/L");
        assertThat(second.attachments()).isEmpty();
    }

    @Test
    @DisplayName("A visit with no doctor or no diagnosis on record has null for them, not an error")
    void missingDoctorAndDiagnosis() {
        encounter.setDoctor(null);
        encounter.setFinalDiagnosis(null);
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of());

        PatientEncounterDetailResponse detail = service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        assertThat(detail.doctor()).isNull();
        assertThat(detail.diagnosis()).isNull();
        assertThat(detail.paraclinicalResults()).isEmpty();
    }

    @Test
    @DisplayName("Opening a visit is recorded in the audit by the visit's id, with counts and never the clinical text")
    void detailIsAudited() {
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED")).thenReturn(List.of());

        service.getCompletedEncounter("usr_patient", null, ENCOUNTER);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq(ENCOUNTER), diff.capture());
        assertThat(diff.getValue()).contains("encounter", "prescriptionCount", "resultCount")
                .doesNotContain("tuân thủ", "I10");
    }

    // ---------------- who may open a visit ----------------

    @Test
    @DisplayName("A visit of another patient is PAT_015 like one that does not exist, and the attempt is audited")
    void visitOfAnotherPatient() {
        encounter.setPatient(Patient.builder().patientId("BN-26-0002").build());

        assertRefusedWith(() -> service.getCompletedEncounter("usr_patient", null, ENCOUNTER), "PAT_015");

        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq(ENCOUNTER), anyString());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verifyNoInteractions(prescriptionRepository, resultRepository);
    }

    @Test
    @DisplayName("A visit that does not exist is PAT_015")
    void unknownVisit() {
        assertRefusedWith(() -> service.getCompletedEncounter("usr_patient", null, "PK-26-9999"), "PAT_015");

        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A visit that is not completed is PAT_015 and nothing of it is read")
    void visitNotCompleted() {
        for (String status : List.of("WAITING", "IN_PROGRESS", "AWAITING_LAB")) {
            encounter.setStatus(status);

            assertRefusedWith(() -> service.getCompletedEncounter("usr_patient", null, ENCOUNTER), "PAT_015");
        }

        verifyNoInteractions(prescriptionRepository, resultRepository, attachmentRepository);
    }

    @Test
    @DisplayName("Asking for another patient in the query is PAT_013, before any visit is read")
    void anotherPatientInTheQuery() {
        assertRefusedWith(() -> service.getCompletedEncounter("usr_patient", "BN-26-0002", ENCOUNTER), "PAT_013");

        verifyNoInteractions(encounterRepository);
    }
}
