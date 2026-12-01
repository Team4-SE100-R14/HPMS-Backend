package com.hpms.service.prescription.impl;

import com.hpms.constant.PrescriptionConstants;
import com.hpms.dto.request.prescription.LockPrescriptionRequest;
import com.hpms.dto.request.prescription.PrescriptionLineRequest;
import com.hpms.dto.request.prescription.ReplacePrescriptionRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.MedicationSafetyCheck;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.enums.AllergySeverity;
import com.hpms.enums.DdiSeverity;
import com.hpms.enums.PrescriptionStatus;
import com.hpms.enums.SafetyDecision;
import com.hpms.exception.AppException;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.prescription.MedicationRepository;
import com.hpms.repository.prescription.MedicationSafetyCheckRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.account.CodeGenerator;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import org.hibernate.exception.ConstraintViolationException;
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
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PrescriptionServiceImplWriteTest {

    private static final Instant NOW = Instant.parse("2026-11-28T03:20:00Z");
    private static final String ENCOUNTER = "PK-26-0089";

    @Mock private PrescriptionRepository prescriptionRepository;
    @Mock private PrescriptionDetailRepository detailRepository;
    @Mock private ClinicalEncounterRepository encounterRepository;
    @Mock private MedicationRepository medicationRepository;
    @Mock private MedicationSafetyCheckRepository safetyCheckRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private CodeGenerator codeGenerator;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private PrescriptionServiceImpl service;
    private ClinicalEncounter encounter;
    private MedicalStaff doctor;
    private Medication amlodipine;
    private Medication paracetamol;
    private final Caller caller = new Caller("usr_doctor", "DOCTOR", Set.of("DEP_OUTPATIENT"));

    @BeforeEach
    void setUp() {
        doctor = MedicalStaff.builder().staffId("NV-26-0002").fullName("Trần Minh Khoa").build();
        encounter = ClinicalEncounter.builder().encounterId(ENCOUNTER)
                .patient(Patient.builder().patientId("BN-26-0901").build()).doctor(doctor)
                .status("IN_PROGRESS").isLocked(false).build();
        amlodipine = medication("TH-0001", "Amlodipine 5mg", "Amlodipine", true);
        paracetamol = medication("TH-0007", "Panadol 500mg", "Paracetamol", true);

        when(medicalStaffRepository.findStaffIdByAccountId("usr_doctor")).thenReturn(Optional.of("NV-26-0002"));
        when(encounterRepository.findByIdForUpdate(ENCOUNTER)).thenReturn(Optional.of(encounter));
        when(prescriptionRepository.findByEncounter_EncounterIdAndStatus(anyString(), anyString()))
                .thenReturn(Optional.empty());
        when(prescriptionRepository.findStandingByEncounterId(anyString(), anyString())).thenReturn(List.of());
        when(prescriptionRepository.saveAndFlush(any(Prescription.class))).thenAnswer(call -> call.getArgument(0));
        when(medicationRepository.findAllById(anyIterable())).thenReturn(List.of(amlodipine, paracetamol));
        when(codeGenerator.next("DT")).thenReturn("DT-26-0087");
        when(detailRepository.findByPrescriptionIds(anyCollection())).thenReturn(List.of());
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());

        service = new PrescriptionServiceImpl(prescriptionRepository, detailRepository, encounterRepository,
                medicationRepository, safetyCheckRepository, new EncounterAccessPolicy(medicalStaffRepository, encounterRepository),
                codeGenerator, audit, Clock.fixed(NOW, ZoneOffset.UTC), transactionManager);
    }

    private static Medication medication(String code, String name, String ingredient, boolean active) {
        return Medication.builder().medicationId(code).medicationCode(code).commercialName(name)
                .activeIngredient(ingredient).dosageStrength("500").unitOfMeasure("mg").administrationRoute("Uống")
                .dosageForm("Viên nén").isActive(active).build();
    }

    private static PrescriptionLineRequest line(String detailId, String medId, int quantity) {
        return new PrescriptionLineRequest(detailId, medId, quantity, "1 viên/lần", "Uống",
                "Sáng 1 viên sau ăn", 30);
    }

    private static SavePrescriptionRequest request(String instructions, PrescriptionLineRequest... lines) {
        return new SavePrescriptionRequest(instructions, List.of(lines));
    }

    private Prescription draft() {
        Prescription draft = Prescription.builder().prescriptionId("DT-26-0087").prescriptionCode("DT-26-0087")
                .encounter(encounter).doctor(doctor).prescribedDateTime(NOW)
                .doctorInstructions("Lời dặn cũ").status("DRAFT").createdAt(NOW).updatedAt(NOW).build();
        when(prescriptionRepository.findById("DT-26-0087")).thenReturn(Optional.of(draft));
        when(prescriptionRepository.findByIdForUpdate("DT-26-0087")).thenReturn(Optional.of(draft));
        return draft;
    }

    private PrescriptionDetail saved(Prescription prescription, String detailId, Medication medication) {
        return PrescriptionDetail.builder().detailId(detailId).prescription(prescription).medication(medication)
                .quantity(30).dosageInstructions("1 viên/lần").administrationRoute("Uống")
                .usageFrequency("Sáng 1 viên sau ăn").durationDays(30).build();
    }

    private void assertCreateRefusedWith(String code, SavePrescriptionRequest req) {
        assertThatThrownBy(() -> service.createDraft(caller, ENCOUNTER, req))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void assertUpdateRefusedWith(String code, SavePrescriptionRequest req) {
        assertThatThrownBy(() -> service.saveDraft(caller, "DT-26-0087", req))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private void assertCancelRefusedWith(String code) {
        assertThatThrownBy(() -> service.cancel(caller, "DT-26-0087"))
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    // ------------------------------------------------------------------
    // First save: creating
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The first save creates the prescription with its code, stamps the time, numbers the lines and records it")
    void createsDraft() {
        SavePrescriptionRequest request = request("Tái khám sau 1 tháng",
                line(null, "TH-0001", 30), line(null, "TH-0007", 20));

        PrescriptionResponse response = service.createDraft(caller, ENCOUNTER, request);

        assertThat(response.prescriptionId()).isEqualTo("DT-26-0087");
        assertThat(response.prescriptionCode()).isEqualTo("DT-26-0087");
        assertThat(response.status()).isEqualTo("DRAFT");
        assertThat(response.prescribedAt()).isEqualTo(NOW);
        assertThat(response.doctor().staffId()).isEqualTo("NV-26-0002");
        assertThat(response.doctorInstructions()).isEqualTo("Tái khám sau 1 tháng");
        assertThat(response.lines()).hasSize(2);
        assertThat(response.lines().get(0).detailId()).isEqualTo("CTDT-DT-26-0087-0001");
        assertThat(response.lines().get(0).medication().commercialName()).isEqualTo("Amlodipine 5mg");
        assertThat(response.lines().get(1).detailId()).isEqualTo("CTDT-DT-26-0087-0002");
        assertThat(response.lines().get(1).medication().commercialName()).isEqualTo("Panadol 500mg");

        ArgumentCaptor<Prescription> savedPrescription = ArgumentCaptor.forClass(Prescription.class);
        verify(prescriptionRepository).saveAndFlush(savedPrescription.capture());
        assertThat(savedPrescription.getValue().getDoctorInstructions()).isEqualTo("Tái khám sau 1 tháng");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PrescriptionDetail>> savedLines = ArgumentCaptor.forClass(List.class);
        verify(detailRepository).saveAll(savedLines.capture());
        assertThat(savedLines.getValue()).hasSize(2);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("ADD"), eq("prescription"), eq("DT-26-0087"), diff.capture());
        assertThat(diff.getValue()).contains("lineCount").contains("2").doesNotContain("Amlodipine");
    }

    @Test
    @DisplayName("Creating when the visit already has a draft or a locked prescription is refused with RX_006")
    void alreadyHasPrescription() {
        SavePrescriptionRequest request = request(null, line(null, "TH-0001", 30));

        when(prescriptionRepository.findByEncounter_EncounterIdAndStatus(ENCOUNTER, "DRAFT"))
                .thenReturn(Optional.of(Prescription.builder().prescriptionId("DT-OLD").build()));
        assertCreateRefusedWith("RX_006", request);

        when(prescriptionRepository.findByEncounter_EncounterIdAndStatus(ENCOUNTER, "DRAFT")).thenReturn(Optional.empty());
        when(prescriptionRepository.findStandingByEncounterId(ENCOUNTER, "LOCKED"))
                .thenReturn(List.of(Prescription.builder().prescriptionId("DT-LOCKED").build()));
        assertCreateRefusedWith("RX_006", request);

        verify(prescriptionRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("Creating with an empty lines list is RX_009, and a medication not in use is RX_010")
    void emptyOrUnavailableMedication() {
        assertCreateRefusedWith("RX_009", new SavePrescriptionRequest("Lời dặn", List.of()));
        assertCreateRefusedWith("RX_009", new SavePrescriptionRequest("Lời dặn", null));

        when(medicationRepository.findAllById(anyIterable())).thenReturn(List.of());
        assertCreateRefusedWith("RX_010", request(null, line(null, "TH-MISSING", 5)));

        Medication outOfUse = medication("TH-OFF", "Ngừng lưu hành", "X", false);
        when(medicationRepository.findAllById(anyIterable())).thenReturn(List.of(outOfUse));
        assertCreateRefusedWith("RX_010", request(null, line(null, "TH-OFF", 5)));
    }

    @Test
    @DisplayName("Another doctor, a signed visit and one not in progress are refused")
    void createRefusals() {
        SavePrescriptionRequest request = request(null, line(null, "TH-0001", 5));

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertCreateRefusedWith("CLI_004", request);

        encounter.setDoctor(doctor);
        encounter.setIsLocked(true);
        encounter.setStatus("COMPLETED");
        assertCreateRefusedWith("CLI_002", request);

        encounter.setIsLocked(false);
        encounter.setStatus("AWAITING_LAB");
        assertCreateRefusedWith("CLI_006", request);
    }

    // ------------------------------------------------------------------
    // Saving again: updating
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Saving again: lines are added, updated and removed to match the request, and instructions change")
    void savesDraftAgain() {
        Prescription draft = draft();
        PrescriptionDetail oldFirst = saved(draft, "CTDT-DT-26-0087-0001", amlodipine);
        PrescriptionDetail oldSecond = saved(draft, "CTDT-DT-26-0087-0002", paracetamol);
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087")))
                .thenReturn(List.of(oldFirst, oldSecond));

        SavePrescriptionRequest request = request("Lời dặn mới",
                new PrescriptionLineRequest("CTDT-DT-26-0087-0001", "TH-0001", 60, "2 viên/lần", "Uống",
                        "Sáng 1 chiều 1", 30),
                line(null, "TH-0007", 10));

        PrescriptionResponse response = service.saveDraft(caller, "DT-26-0087", request);

        assertThat(draft.getDoctorInstructions()).isEqualTo("Lời dặn mới");
        assertThat(draft.getUpdatedAt()).isEqualTo(NOW);
        assertThat(oldFirst.getQuantity()).isEqualTo(60);
        assertThat(oldFirst.getDosageInstructions()).isEqualTo("2 viên/lần");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PrescriptionDetail>> removed = ArgumentCaptor.forClass(List.class);
        verify(detailRepository).deleteAll(removed.capture());
        assertThat(removed.getValue()).extracting(PrescriptionDetail::getDetailId)
                .containsExactly("CTDT-DT-26-0087-0002");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PrescriptionDetail>> added = ArgumentCaptor.forClass(List.class);
        verify(detailRepository).saveAll(added.capture());
        assertThat(added.getValue()).hasSize(1);
        assertThat(added.getValue().get(0).getDetailId()).isEqualTo("CTDT-DT-26-0087-0003");

        assertThat(response.lines()).hasSize(2);
        assertThat(response.lines().get(0).detailId()).isEqualTo("CTDT-DT-26-0087-0001");
        assertThat(response.lines().get(1).detailId()).isEqualTo("CTDT-DT-26-0087-0003");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("UPDATE"), eq("prescription"), eq("DT-26-0087"), diff.capture());
        assertThat(diff.getValue()).contains("linesAdded").contains("1")
                .contains("linesChanged").contains("1")
                .contains("linesRemoved").contains("1");
    }

    @Test
    @DisplayName("Saving what is already there touches and audits nothing")
    void savingSameContentChangesNothing() {
        Prescription draft = draft();
        PrescriptionDetail line = saved(draft, "CTDT-DT-26-0087-0001", amlodipine);
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        SavePrescriptionRequest request = request("Lời dặn cũ",
                new PrescriptionLineRequest("CTDT-DT-26-0087-0001", "TH-0001", 30, "1 viên/lần", "Uống",
                        "Sáng 1 viên sau ăn", 30));

        PrescriptionResponse response = service.saveDraft(caller, "DT-26-0087", request);

        assertThat(response.lines()).hasSize(1);
        verify(detailRepository, never()).deleteAll(anyIterable());
        verify(detailRepository, never()).saveAll(anyIterable());
        verify(audit, never()).record(anyString(), eq("UPDATE"), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A line from another prescription, or the same line twice, is refused with RX_011")
    void lineFromAnotherPrescription() {
        Prescription draft = draft();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087")))
                .thenReturn(List.of(saved(draft, "CTDT-DT-26-0087-0001", amlodipine)));

        assertUpdateRefusedWith("RX_011", request(null, line("CTDT-DT-26-0001-0001", "TH-0001", 5)));
        assertUpdateRefusedWith("RX_011", request(null,
                line("CTDT-DT-26-0087-0001", "TH-0001", 5), line("CTDT-DT-26-0087-0001", "TH-0001", 6)));
    }

    @Test
    @DisplayName("A locked prescription is refused with RX_007 and a cancelled one with RX_008, and nothing changes")
    void finalPrescriptionsAreNotChanged() {
        Prescription draft = draft();
        SavePrescriptionRequest request = request("Lời dặn mới", line(null, "TH-0001", 5));

        draft.setStatus("LOCKED");
        assertUpdateRefusedWith("RX_007", request);
        draft.setStatus("CANCELLED");
        assertUpdateRefusedWith("RX_008", request);

        assertThat(draft.getDoctorInstructions()).isEqualTo("Lời dặn cũ");
        verify(detailRepository, never()).saveAll(anyIterable());
    }

    @Test
    @DisplayName("Another doctor, an unknown prescription and a visit that is no longer in progress are refused")
    void updateRefusals() {
        Prescription draft = draft();
        SavePrescriptionRequest request = request(null, line(null, "TH-0001", 5));

        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertUpdateRefusedWith("CLI_004", request);

        encounter.setDoctor(doctor);
        encounter.setStatus("AWAITING_LAB");
        assertUpdateRefusedWith("CLI_006", request);

        when(prescriptionRepository.findById("DT-26-0087")).thenReturn(Optional.empty());
        assertUpdateRefusedWith("RX_001", request);
        assertThat(draft.getStatus()).isEqualTo("DRAFT");
    }

    @Test
    @DisplayName("The visit is locked before the prescription, with the lock the sign-off takes")
    void locksTheVisitFirst() {
        Prescription draft = draft();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of());

        service.saveDraft(caller, "DT-26-0087", request("Lời dặn mới", line(null, "TH-0001", 5)));

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(encounterRepository, prescriptionRepository);
        order.verify(encounterRepository).findByIdForUpdate(ENCOUNTER);
        order.verify(prescriptionRepository).findByIdForUpdate("DT-26-0087");
        assertThat(draft.getDoctorInstructions()).isEqualTo("Lời dặn mới");
    }

    // ------------------------------------------------------------------
    // Cancelling (UC-PRES-04.1.f)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A draft is cancelled: kept as CANCELLED, recorded, and the lines are still shown")
    void cancelsTheDraft() {
        Prescription draft = draft();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087")))
                .thenReturn(List.of(saved(draft, "CTDT-DT-26-0087-0001", amlodipine)));

        PrescriptionResponse response = service.cancel(caller, "DT-26-0087");

        assertThat(draft.getStatus()).isEqualTo("CANCELLED");
        assertThat(draft.getUpdatedAt()).isEqualTo(NOW);
        assertThat(response.status()).isEqualTo("CANCELLED");
        assertThat(response.lines()).hasSize(1);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("CANCEL"), eq("prescription"), eq("DT-26-0087"), diff.capture());
        assertThat(diff.getValue()).contains("DRAFT").contains("CANCELLED");
    }

    @Test
    @DisplayName("A draft can still be cancelled while the visit awaits results")
    void cancelWhileAwaitingResults() {
        Prescription draft = draft();
        encounter.setStatus("AWAITING_LAB");

        service.cancel(caller, "DT-26-0087");

        assertThat(draft.getStatus()).isEqualTo("CANCELLED");
    }

    @Test
    @DisplayName("A locked prescription is never cancelled (RX_007), a cancelled one is not cancelled twice (RX_008)")
    void cancelRefusals() {
        Prescription draft = draft();

        draft.setStatus("LOCKED");
        assertCancelRefusedWith("RX_007");
        draft.setStatus("CANCELLED");
        assertCancelRefusedWith("RX_008");

        assertThat(draft.getStatus()).isEqualTo("CANCELLED");
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit, org.mockito.Mockito.times(2)).recordRefusal(eq("usr_doctor"), eq("CANCEL"), eq("prescription"),
                eq("DT-26-0087"), diff.capture());
        assertThat(diff.getValue()).contains("RX_008");
    }

    @Test
    @DisplayName("Only the doctor of the visit cancels, and an unknown prescription is RX_001")
    void cancelOnlyByTheDoctorOfTheVisit() {
        Prescription draft = draft();
        encounter.setDoctor(MedicalStaff.builder().staffId("NV-26-0009").build());
        assertCancelRefusedWith("CLI_004");
        assertThat(draft.getStatus()).isEqualTo("DRAFT");

        when(prescriptionRepository.findById("DT-26-0087")).thenReturn(Optional.empty());
        assertCancelRefusedWith("RX_001");
    }

    @Test
    @DisplayName("Lock succeeds when safety check allows and prescription has lines")
    void lockSuccessWhenSafetyCheckAllows() {
        Prescription draft = draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck check = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .prescription(draft)
                .systemDecision(SafetyDecision.ALLOW.name())
                .evaluationDateTime(NOW)
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(check));

        PrescriptionResponse locked = service.lock(caller, "DT-26-0087", null);

        assertThat(locked.status()).isEqualTo("LOCKED");
        assertThat(draft.getStatus()).isEqualTo("LOCKED");
        verify(prescriptionRepository).saveAndFlush(draft);
    }

    @Test
    @DisplayName("Lock succeeds when warning decision is justified")
    void lockSuccessWhenWarningWithJustification() {
        Prescription draft = draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck check = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .prescription(draft)
                .systemDecision(SafetyDecision.WARNING.name())
                .clinicalJustification("Bệnh nhân dùng ổn định nhiều năm")
                .evaluationDateTime(NOW)
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(check));

        PrescriptionResponse locked = service.lock(caller, "DT-26-0087", null);

        assertThat(locked.status()).isEqualTo("LOCKED");
    }

    @Test
    @DisplayName("Lock refuses when no safety check has been recorded (RX_012)")
    void lockRefusesWhenNoSafetyCheck() {
        draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", null))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_012"));
    }

    @Test
    @DisplayName("Lock refuses when safety check decision is BLOCK (RX_003)")
    void lockRefusesWhenBlocked() {
        draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck check = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .systemDecision(SafetyDecision.BLOCK.name())
                .ddiSeverity(DdiSeverity.SEVERE.name())
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(check));

        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", null))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_003"));
    }

    @Test
    @DisplayName("Lock refuses when warning lacks justification (RX_013)")
    void lockRefusesWhenWarningWithoutJustification() {
        draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck check = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .systemDecision(SafetyDecision.WARNING.name())
                .clinicalJustification(null)
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(check));

        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", new LockPrescriptionRequest(null)))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_013"));
    }

    @Test
    @DisplayName("Replace copies lines and creates new draft referencing locked parent")
    void replaceSuccessFromLockedParent() {
        Prescription parent = draft();
        parent.setStatus(PrescriptionStatus.LOCKED.name());

        PrescriptionDetail parentLine = PrescriptionDetail.builder()
                .detailId("CTDT-0001")
                .prescription(parent)
                .medication(amlodipine)
                .quantity(30)
                .durationDays(30)
                .dosageInstructions("1 viên/ngày")
                .administrationRoute("Uống")
                .usageFrequency("Sáng")
                .build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(parentLine));
        when(prescriptionRepository.existsByParentPrescription_PrescriptionIdAndStatusNot(eq("DT-26-0087"), anyString()))
                .thenReturn(false);
        when(codeGenerator.next("DT")).thenReturn("DT-26-0088");

        PrescriptionResponse replacement = service.replace(caller, "DT-26-0087",
                new ReplacePrescriptionRequest("Đổi sang thuốc phối hợp liều thấp"));

        assertThat(replacement.prescriptionId()).isEqualTo("DT-26-0088");
        assertThat(replacement.status()).isEqualTo("DRAFT");
        assertThat(replacement.replacesPrescriptionId()).isEqualTo("DT-26-0087");
        assertThat(replacement.replacementReason()).isEqualTo("Đổi sang thuốc phối hợp liều thấp");
        verify(detailRepository).saveAll(anyCollection());
    }

    @Test
    @DisplayName("Replace refuses when parent is not locked (RX_014)")
    void replaceRefusesWhenParentNotLocked() {
        Prescription parent = draft(); // status is DRAFT

        assertThatThrownBy(() -> service.replace(caller, "DT-26-0087",
                new ReplacePrescriptionRequest("Đổi thuốc vì không đáp ứng")))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_014"));
    }

    @Test
    @DisplayName("Replace refuses when an active replacement already exists (RX_015)")
    void replaceRefusesWhenActiveReplacementExists() {
        Prescription parent = draft();
        parent.setStatus(PrescriptionStatus.LOCKED.name());
        when(prescriptionRepository.existsByParentPrescription_PrescriptionIdAndStatusNot(eq("DT-26-0087"), eq("CANCELLED")))
                .thenReturn(true);

        assertThatThrownBy(() -> service.replace(caller, "DT-26-0087",
                new ReplacePrescriptionRequest("Đổi thuốc lần 2")))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_015"));
        verify(audit).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("prescription"), eq("DT-26-0087"), anyString());
    }

    @Test
    @DisplayName("Lock refuses when safety check is older than the latest draft edit (RX_012) and audits refusal")
    void lockRefusesStaleSafetyCheck() {
        Prescription draft = draft();
        draft.setUpdatedAt(NOW);
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck staleCheck = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .prescription(draft)
                .systemDecision(SafetyDecision.ALLOW.name())
                .evaluationDateTime(NOW.minusSeconds(1))
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(staleCheck));

        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", null))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_012"));

        verify(prescriptionRepository, never()).saveAndFlush(any());
        verify(audit).recordRefusal(eq("usr_doctor"), eq("LOCK"), eq("prescription"), eq("DT-26-0087"), anyString());
    }

    @Test
    @DisplayName("Lock refuses when encounter is not IN_PROGRESS (CLI_006) or already finalized (CLI_002)")
    void lockRefusesWhenEncounterCannotPrescribe() {
        draft();
        encounter.setStatus("AWAITING_LAB");
        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", null))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("CLI_006"));

        encounter.setStatus("COMPLETED");
        encounter.setIsLocked(true);
        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", null))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("CLI_002"));
    }

    @Test
    @DisplayName("Lock with new override justification saves snapshot and audits the new safety check id")
    void lockWithOverrideJustificationAuditsNewSnapshotId() {
        Prescription draft = draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));

        MedicationSafetyCheck warningCheck = MedicationSafetyCheck.builder()
                .checkId("KTAT-26-0001")
                .prescription(draft)
                .systemDecision(SafetyDecision.WARNING.name())
                .clinicalJustification(null)
                .evaluationDateTime(NOW)
                .build();
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(warningCheck));
        when(codeGenerator.next("KTAT")).thenReturn("KTAT-26-0002");

        PrescriptionResponse locked = service.lock(caller, "DT-26-0087",
                new LockPrescriptionRequest("Bệnh nhân dung nạp tốt và được theo dõi sát"));

        assertThat(locked.status()).isEqualTo("LOCKED");
        verify(safetyCheckRepository).saveAndFlush(any(MedicationSafetyCheck.class));
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_doctor"), eq("LOCK"), eq("prescription"), eq("DT-26-0087"), diff.capture());
        assertThat(diff.getValue()).contains("KTAT-26-0002").doesNotContain("KTAT-26-0001");
    }

    @Test
    @DisplayName("Lock with a new justification reloads the prescription and its lines after drawing the code")
    void lockOverrideReloadsEntitiesAfterCodeGeneration() {
        Prescription draft = draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(
                MedicationSafetyCheck.builder().checkId("KTAT-26-0001").prescription(draft)
                        .systemDecision(SafetyDecision.WARNING.name()).evaluationDateTime(NOW).build()));
        when(codeGenerator.next("KTAT")).thenReturn("KTAT-26-0002");

        service.lock(caller, "DT-26-0087", new LockPrescriptionRequest("Đã cân nhắc lợi ích điều trị"));

        // CodeGenerator clears the persistence context: everything used afterwards must be loaded again.
        InOrder order = inOrder(codeGenerator, prescriptionRepository, detailRepository, safetyCheckRepository);
        order.verify(codeGenerator).next("KTAT");
        order.verify(prescriptionRepository).findByIdForUpdate("DT-26-0087");
        order.verify(detailRepository).findByPrescriptionIds(List.of("DT-26-0087"));
        order.verify(safetyCheckRepository).saveAndFlush(any(MedicationSafetyCheck.class));
    }

    @Test
    @DisplayName("Lock without a new justification draws no code and loads nothing twice")
    void lockWithoutOverrideDrawsNoCode() {
        Prescription draft = draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").prescription(draft)
                .medication(amlodipine).quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(
                MedicationSafetyCheck.builder().checkId("KTAT-26-0001").prescription(draft)
                        .systemDecision(SafetyDecision.WARNING.name())
                        .clinicalJustification("Đã cân nhắc lợi ích điều trị").evaluationDateTime(NOW).build()));

        // Same justification as the one already recorded, with whitespace the request trims away.
        service.lock(caller, "DT-26-0087", new LockPrescriptionRequest("  Đã cân nhắc lợi ích điều trị  "));

        verify(codeGenerator, never()).next("KTAT");
        verify(safetyCheckRepository, never()).saveAndFlush(any(MedicationSafetyCheck.class));
        verify(detailRepository, times(1)).findByPrescriptionIds(List.of("DT-26-0087"));
    }

    // ------------------------------------------------------------------
    // Concurrent duplicates refused by the unique indexes
    // ------------------------------------------------------------------

    /** What Spring raises when PostgreSQL refuses an insert on {@code constraintName}, name parsed by Hibernate. */
    private static DataIntegrityViolationException uniqueViolationNamed(String constraintName) {
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("duplicate key", new SQLException("23505"), constraintName));
    }

    /** The same, when Hibernate could not parse the name and only the PostgreSQL message quotes it. */
    private static DataIntegrityViolationException uniqueViolationInMessage(String constraintName) {
        return new DataIntegrityViolationException("could not execute statement", new SQLException(
                "ERROR: duplicate key value violates unique constraint \"" + constraintName + "\""));
    }

    @Test
    @DisplayName("Two first saves racing: the index refusal of the second becomes RX_006 (409) and is audited")
    void concurrentFirstSaveIsRefusedWithRx006() {
        when(prescriptionRepository.saveAndFlush(any(Prescription.class)))
                .thenThrow(uniqueViolationNamed(PrescriptionConstants.UNIQUE_DRAFT_PER_ENCOUNTER));

        assertThatThrownBy(() -> service.createDraft(caller, ENCOUNTER, request(null, line(null, "TH-0001", 30))))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> {
                    assertThat(((AppException) ex).getCode()).isEqualTo("RX_006");
                    assertThat(((AppException) ex).getHttpStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
        verify(audit).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("prescription"), eq(ENCOUNTER), anyString());
    }

    @Test
    @DisplayName("Two replacements racing: the index refusal of the second becomes RX_015, found from the message")
    void concurrentReplacementIsRefusedWithRx015() {
        Prescription parent = draft();
        parent.setStatus(PrescriptionStatus.LOCKED.name());
        when(prescriptionRepository.saveAndFlush(any(Prescription.class)))
                .thenThrow(uniqueViolationInMessage(PrescriptionConstants.UNIQUE_PENDING_REPLACEMENT));

        assertThatThrownBy(() -> service.replace(caller, "DT-26-0087",
                new ReplacePrescriptionRequest("Đổi thuốc vì không đáp ứng")))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_015"));
        verify(audit).recordRefusal(eq("usr_doctor"), eq("ADD"), eq("prescription"), eq("DT-26-0087"), anyString());
    }

    @Test
    @DisplayName("A replacement racing with a new draft of the visit: the draft index refusal becomes RX_006")
    void replacementRacingWithDraftIsRefusedWithRx006() {
        Prescription parent = draft();
        parent.setStatus(PrescriptionStatus.LOCKED.name());
        when(prescriptionRepository.saveAndFlush(any(Prescription.class)))
                .thenThrow(uniqueViolationNamed(PrescriptionConstants.UNIQUE_DRAFT_PER_ENCOUNTER));

        assertThatThrownBy(() -> service.replace(caller, "DT-26-0087",
                new ReplacePrescriptionRequest("Đổi thuốc vì không đáp ứng")))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_006"));
    }

    @Test
    @DisplayName("Any other integrity violation is a real fault: rethrown unchanged, not disguised as a conflict")
    void otherViolationIsRethrown() {
        DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                "could not execute statement", new SQLException("null value in column \"doctor_id\""));
        when(prescriptionRepository.saveAndFlush(any(Prescription.class))).thenThrow(notNullViolation);

        assertThatThrownBy(() -> service.createDraft(caller, ENCOUNTER, request(null, line(null, "TH-0001", 30))))
                .isSameAs(notNullViolation);
        verify(audit, never()).recordRefusal(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Lock refuses a WARNING whose justification is only whitespace (RX_013)")
    void lockRefusesBlankJustification() {
        draft();
        PrescriptionDetail line = PrescriptionDetail.builder().detailId("CTDT-0001").quantity(30).durationDays(30).build();
        when(detailRepository.findByPrescriptionIds(List.of("DT-26-0087"))).thenReturn(List.of(line));
        when(safetyCheckRepository.findLatestByPrescriptionId("DT-26-0087")).thenReturn(Optional.of(
                MedicationSafetyCheck.builder().checkId("KTAT-26-0001")
                        .systemDecision(SafetyDecision.WARNING.name()).evaluationDateTime(NOW).build()));

        assertThatThrownBy(() -> service.lock(caller, "DT-26-0087", new LockPrescriptionRequest("          ")))
                .isInstanceOf(AppException.class)
                .satisfies(ex -> assertThat(((AppException) ex).getCode()).isEqualTo("RX_013"));
    }
}
