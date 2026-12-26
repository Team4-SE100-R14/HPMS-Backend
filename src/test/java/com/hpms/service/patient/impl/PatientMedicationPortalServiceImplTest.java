package com.hpms.service.patient.impl;

import com.hpms.dto.response.patient.PatientMedicationResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.patient.Patient;
import com.hpms.entity.prescription.Medication;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.exception.AppException;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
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
import org.springframework.data.domain.PageRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientMedicationPortalServiceImplTest {

    /** Prescribed on 28 September 2026 in Vietnam (UTC+7), at ten in the morning. */
    private static final Instant PRESCRIBED = Instant.parse("2026-09-28T03:00:00Z");

    @Mock private PatientRepository patientRepository;
    @Mock private PrescriptionDetailRepository detailRepository;
    @Mock private AccountAuditRecorder audit;

    private Patient patient;
    private ClinicalEncounter encounter;

    @BeforeEach
    void setUp() {
        patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An").build();
        when(patientRepository.findByUser_UserId("usr_patient")).thenReturn(Optional.of(patient));
        encounter = ClinicalEncounter.builder().encounterId("PK-26-0128").patient(patient).build();
    }

    /** The service as it is on the given day (the moment is the given instant). */
    private PatientMedicationPortalServiceImpl serviceAt(String instant) {
        return new PatientMedicationPortalServiceImpl(new PortalPatientResolver(patientRepository, audit),
                detailRepository, audit, Clock.fixed(Instant.parse(instant), ZoneOffset.UTC));
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private PrescriptionDetail line(String id, String medicineName, Instant prescribedAt, int days) {
        MedicalStaff doctor = MedicalStaff.builder().staffId("NV-1").fullName("Phan Huỳnh Hùng").build();
        Prescription prescription = Prescription.builder().prescriptionId("P-" + id).prescriptionCode("DT-" + id)
                .encounter(encounter).doctor(doctor).prescribedDateTime(prescribedAt).status("LOCKED").build();
        Medication medication = Medication.builder().medicationId("M-" + id).commercialName(medicineName)
                .activeIngredient(medicineName + " besylate").dosageStrength("5mg").unitOfMeasure("Viên")
                .administrationRoute("ORAL").build();
        return PrescriptionDetail.builder().detailId("D-" + id).prescription(prescription).medication(medication)
                .quantity(30).usageFrequency("1 viên/ngày").dosageInstructions("Uống vào buổi sáng sau ăn")
                .durationDays(days).build();
    }

    private Page<PatientMedicationResponse> listAt(String instant, PrescriptionDetail... lines) {
        when(detailRepository.findStandingByPatient("BN-26-0001", "COMPLETED", "LOCKED")).thenReturn(List.of(lines));
        return serviceAt(instant).listCurrent("usr_patient", null, PageRequest.of(0, 10));
    }

    // ---------------- what is shown for a medicine ----------------

    @Test
    @DisplayName("A medicine in its course has the name, strength, how to take it, the dates and the days left, and "
            + "where it comes from")
    void medicine() {
        PatientMedicationResponse medicine = listAt("2026-10-10T03:00:00Z",
                line("1", "Amlodipine", PRESCRIBED, 30)).getContent().get(0);

        assertThat(medicine.medicationName()).isEqualTo("Amlodipine");
        assertThat(medicine.activeIngredient()).isEqualTo("Amlodipine besylate");
        assertThat(medicine.strength()).isEqualTo("5mg");
        assertThat(medicine.usageFrequency()).isEqualTo("1 viên/ngày");
        assertThat(medicine.dosageInstructions()).isEqualTo("Uống vào buổi sáng sau ăn");
        assertThat(medicine.administrationRoute()).isEqualTo("ORAL");
        assertThat(medicine.quantity()).isEqualTo(30);
        assertThat(medicine.unit()).isEqualTo("Viên");
        assertThat(medicine.durationDays()).isEqualTo(30);
        assertThat(medicine.startDate()).isEqualTo(LocalDate.of(2026, 9, 28));
        assertThat(medicine.endDate()).isEqualTo(LocalDate.of(2026, 10, 27));
        assertThat(medicine.daysLeft()).isEqualTo(17);
        assertThat(medicine.status()).isEqualTo("ACTIVE");
        assertThat(medicine.prescriptionCode()).isEqualTo("DT-1");
        assertThat(medicine.encounterId()).isEqualTo("PK-26-0128");
        assertThat(medicine.doctorName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(medicine.doctorInstructions()).isNull();
    }

    @Test
    @DisplayName("Doctor instructions from the prescription are forwarded to the medication response (PT-06)")
    void doctorInstructionsForwarded() {
        PrescriptionDetail withInstructions = line("1", "Amlodipine", PRESCRIBED, 30);
        withInstructions.getPrescription().setDoctorInstructions("  Uống đều mỗi sáng, không tự ý ngưng thuốc.  ");

        PatientMedicationResponse medicine = listAt("2026-10-10T03:00:00Z", withInstructions).getContent().get(0);

        assertThat(medicine.doctorInstructions()).isEqualTo("Uống đều mỗi sáng, không tự ý ngưng thuốc.");
    }

    @Test
    @DisplayName("When SQL active-ID query returns IDs, only the requested page slice is hydrated (PT-07)")
    void sqlFilteredActiveIdsPath() {
        PrescriptionDetail d2 = line("2", "Losartan", PRESCRIBED, 30);
        LocalDate today = LocalDate.of(2026, 10, 10);
        when(detailRepository.findActiveStandingDetailIds("BN-26-0001", "COMPLETED", "LOCKED", today))
                .thenReturn(List.of("D-1", "D-2", "D-3"));
        when(detailRepository.findDetailedByIds(List.of("D-2"))).thenReturn(List.of(d2));

        Page<PatientMedicationResponse> page = serviceAt("2026-10-10T03:00:00Z")
                .listCurrent("usr_patient", null, PageRequest.of(1, 1));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(PatientMedicationResponse::medicationName)
                .containsExactly("Losartan");
    }

    @Test
    @DisplayName("The route of the line shows when it has one, otherwise the medicine's own")
    void route() {
        PrescriptionDetail withRoute = line("1", "Amlodipine", PRESCRIBED, 30);
        withRoute.setAdministrationRoute("SUBLINGUAL");

        assertThat(listAt("2026-09-29T03:00:00Z", withRoute).getContent().get(0).administrationRoute())
                .isEqualTo("SUBLINGUAL");
    }

    // ---------------- the edges of a course, by the hospital's calendar ----------------

    @Test
    @DisplayName("The day it is prescribed is the first day of the course, with the whole duration still left")
    void firstDay() {
        PatientMedicationResponse medicine = listAt("2026-09-28T03:30:00Z",
                line("1", "Amlodipine", PRESCRIBED, 30)).getContent().get(0);

        assertThat(medicine.daysLeft()).isEqualTo(29);
    }

    @Test
    @DisplayName("The last day of the course still shows, with 0 days left")
    void lastDay() {
        // 30 days from 28 September: the last day is 27 October
        PatientMedicationResponse medicine = listAt("2026-10-27T16:00:00Z",
                line("1", "Amlodipine", PRESCRIBED, 30)).getContent().get(0);

        assertThat(medicine.endDate()).isEqualTo(LocalDate.of(2026, 10, 27));
        assertThat(medicine.daysLeft()).isZero();
    }

    @Test
    @DisplayName("The day after the course is over the medicine is gone")
    void dayAfter() {
        // 17:00 UTC on 27 October is already 28 October in Vietnam
        assertThat(listAt("2026-10-27T17:00:00Z", line("1", "Amlodipine", PRESCRIBED, 30)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("A one-day course shows on the day it is prescribed and not the next")
    void oneDayCourse() {
        PrescriptionDetail oneDay = line("1", "Paracetamol", PRESCRIBED, 1);

        assertThat(listAt("2026-09-28T10:00:00Z", oneDay).getContent()).hasSize(1);
        assertThat(listAt("2026-09-28T17:00:00Z", oneDay).getContent()).isEmpty();
    }

    @Test
    @DisplayName("A prescription written in the evening counts from that Vietnamese day, not from the UTC day")
    void prescribedLateInTheEvening() {
        // 18:30 UTC on 28 September is 01:30 on 29 September in Vietnam
        Instant lateEvening = Instant.parse("2026-09-28T18:30:00Z");

        PatientMedicationResponse medicine = listAt("2026-09-29T00:30:00Z",
                line("1", "Amlodipine", lateEvening, 30)).getContent().get(0);

        assertThat(medicine.startDate()).isEqualTo(LocalDate.of(2026, 9, 29));
    }

    @Test
    @DisplayName("A course that has not started, and a line with no valid duration, are not shown")
    void notStartedOrNoDuration() {
        assertThat(listAt("2026-09-20T03:00:00Z", line("1", "Amlodipine", PRESCRIBED, 30)).getContent()).isEmpty();
        assertThat(listAt("2026-09-29T03:00:00Z", line("2", "Amlodipine", PRESCRIBED, 0)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("Only the medicines still in their course are listed, the others left out")
    void onlyCurrentOnes() {
        Page<PatientMedicationResponse> page = listAt("2026-10-10T03:00:00Z",
                line("1", "Amlodipine", PRESCRIBED, 30),
                line("2", "Amoxicillin", PRESCRIBED, 7),                       // ended on 4 October
                line("3", "Losartan", Instant.parse("2026-10-05T03:00:00Z"), 90));

        assertThat(page.getContent()).extracting(PatientMedicationResponse::medicationName)
                .containsExactly("Amlodipine", "Losartan");
        assertThat(page.getTotalElements()).isEqualTo(2);
    }

    // ---------------- paging ----------------

    @Test
    @DisplayName("The page is cut from the medicines still in their course, and the total counts all of them")
    void paging() {
        List<PrescriptionDetail> lines = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            lines.add(line(String.valueOf(i), "Thuốc " + i, PRESCRIBED, 30));
        }
        lines.add(line("old", "Thuốc cũ", Instant.parse("2026-01-01T03:00:00Z"), 5));   // long over
        when(detailRepository.findStandingByPatient("BN-26-0001", "COMPLETED", "LOCKED")).thenReturn(lines);
        PatientMedicationPortalServiceImpl service = serviceAt("2026-10-10T03:00:00Z");

        Page<PatientMedicationResponse> second = service.listCurrent("usr_patient", null, PageRequest.of(1, 2));
        Page<PatientMedicationResponse> beyond = service.listCurrent("usr_patient", null, PageRequest.of(9, 2));

        assertThat(second.getTotalElements()).isEqualTo(5);
        assertThat(second.getTotalPages()).isEqualTo(3);
        assertThat(second.getContent()).extracting(PatientMedicationResponse::medicationName)
                .containsExactly("Thuốc 3", "Thuốc 4");
        assertThat(beyond.getContent()).isEmpty();
        assertThat(beyond.getTotalElements()).isEqualTo(5);
    }

    @Test
    @DisplayName("A patient taking nothing gets an empty page")
    void nothing() {
        assertThat(listAt("2026-10-10T03:00:00Z").getContent()).isEmpty();
    }

    // ---------------- who may read ----------------

    @Test
    @DisplayName("The read is recorded in the audit with the card and the count, and no medicine name")
    void isAudited() {
        listAt("2026-10-10T03:00:00Z", line("1", "Amlodipine", PRESCRIBED, 30));

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("medications", "count").doesNotContain("Amlodipine");
    }

    @Test
    @DisplayName("Asking for another patient is refused with PAT_013 and nothing is read")
    void anotherPatient() {
        PatientMedicationPortalServiceImpl service = serviceAt("2026-10-10T03:00:00Z");

        assertRefusedWith(() -> service.listCurrent("usr_patient", "BN-26-0002", PageRequest.of(0, 10)), "PAT_013");

        verifyNoInteractions(detailRepository);
        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0002"),
                anyString());
    }

    @Test
    @DisplayName("An account that belongs to no patient is refused with PAT_014")
    void orphanAccount() {
        PatientMedicationPortalServiceImpl service = serviceAt("2026-10-10T03:00:00Z");

        assertRefusedWith(() -> service.listCurrent("usr_orphan", null, PageRequest.of(0, 10)), "PAT_014");

        verifyNoInteractions(detailRepository);
    }
}
