package com.hpms.integration.patient;

import com.hpms.converter.PiiStringConverter;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.prescription.Prescription;
import com.hpms.entity.prescription.PrescriptionDetail;
import com.hpms.repository.consultation.ChronicConditionRow;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.PatientEncounterRow;
import com.hpms.repository.paraclinical.PatientResultRow;
import com.hpms.repository.inpatient.InpatientRecordRepository;
import com.hpms.repository.inpatient.InpatientSummaryRow;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.prescription.PrescriptionDetailRepository;
import com.hpms.repository.prescription.PrescriptionRepository;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.support.TestContainers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The queries behind the patient portal against a real PostgreSQL and the migrated schema: the chronic diseases of a
 * patient, the list of completed visits, the prescriptions that stand and the completed paraclinical results. A JPA
 * slice (no web, no Redis); each test rolls back. Prescriptions and orders are written while the visit is still open,
 * and the visit is then completed, because the database refuses work on a locked visit.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, PatientPortalRepositoryTest.CipherConfig.class})
class PatientPortalRepositoryTest {

    @TestConfiguration
    static class CipherConfig {
        @Bean
        PiiCipher piiCipher() {
            return new AesGcmPiiCipher(new byte[32]);
        }
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        var postgres = TestContainers.postgres();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    private static final Instant JULY = Instant.parse("2026-07-10T03:00:00Z");
    private static final Instant AUGUST = Instant.parse("2026-08-10T03:00:00Z");
    private static final Instant SEPTEMBER = Instant.parse("2026-09-28T03:00:00Z");

    @Autowired private ClinicalEncounterRepository encounters;
    @Autowired private PrescriptionRepository prescriptions;
    @Autowired private PrescriptionDetailRepository prescriptionDetails;
    @Autowired private ParaclinicalOrderDetailRepository results;
    @Autowired private InpatientRecordRepository inpatients;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void catalogAndPeople() {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, is_active) "
                + "VALUES ('DEP_CARDIO', 'Khoa Tim mạch', 'OUTPATIENT', TRUE)");
        jdbc.update("INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, address, "
                + "role, department_code) VALUES ('NV-1', 'Phan Huỳnh Hùng', DATE '1975-01-01', 'MALE', '0900000001', "
                + "'Hà Nội', 'DOCTOR', 'DEP_CARDIO')");
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi, is_chronic_disease) VALUES "
                + "('I10', 'Bệnh tăng huyết áp vô căn (nguyên phát)', TRUE), "
                + "('E11', 'Đái tháo đường type 2', TRUE), ('J00', 'Viêm mũi họng cấp', FALSE)");
        patient("BN-1");
        patient("BN-2");
    }

    private void patient(String id) {
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "phone_number_hash, emergency_contact_name, emergency_contact_phone) "
                + "VALUES (?, 'Bệnh nhân', DATE '1985-08-15', 'MALE', '0900000000', ?, 'Người thân', '0900000009')",
                id, "hash-" + id);
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", "rec-" + id, id);
    }

    /** A visit that is still open (so prescriptions and orders may be added); {@link #complete} closes it. */
    private void openEncounter(String id, String patient, String finalDiagnosis, Instant at) {
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                        + "chief_complaint, final_icd10_code, treatment_conclusion, status) "
                        + "VALUES (?, ?, ?, 'NV-1', ?, 'Đau đầu', ?, 'Tái khám sau 30 ngày', 'IN_PROGRESS')",
                id, patient, "rec-" + patient, Timestamp.from(at), finalDiagnosis);
    }

    private void complete(String id, Instant at) {
        jdbc.update("UPDATE clinical_encounter SET status = 'COMPLETED', is_locked = TRUE, completion_time = ?, "
                + "locked_at = ? WHERE encounter_id = ?", Timestamp.from(at), Timestamp.from(at), id);
    }

    private void completedEncounter(String id, String patient, String finalDiagnosis, Instant at) {
        openEncounter(id, patient, finalDiagnosis, at);
        complete(id, at.plusSeconds(3600));
    }

    // ---------------- chronic diseases ----------------

    @Test
    @DisplayName("The chronic diseases come from completed visits only, one line per disease with its first and "
            + "latest date, and never another patient's")
    void chronicConditions() {
        completedEncounter("PK-1", "BN-1", "I10", JULY);
        completedEncounter("PK-2", "BN-1", "I10", SEPTEMBER);
        completedEncounter("PK-3", "BN-1", "J00", AUGUST);      // not a chronic disease
        openEncounter("PK-4", "BN-1", "E11", SEPTEMBER);        // not completed: not a diagnosis yet
        completedEncounter("PK-5", "BN-2", "E11", AUGUST);      // another patient

        List<ChronicConditionRow> rows = encounters.findChronicConditions("BN-1", "COMPLETED");

        assertThat(rows).hasSize(1);
        ChronicConditionRow row = rows.get(0);
        assertThat(row.icd10Code()).isEqualTo("I10");
        assertThat(row.diseaseName()).isEqualTo("Bệnh tăng huyết áp vô căn (nguyên phát)");
        assertThat(row.firstDiagnosedAt()).isEqualTo(JULY.plusSeconds(3600));
        assertThat(row.lastDiagnosedAt()).isEqualTo(SEPTEMBER.plusSeconds(3600));
    }

    @Test
    @DisplayName("Several chronic diseases are listed the most recently diagnosed first")
    void chronicConditionsOrder() {
        completedEncounter("PK-1", "BN-1", "I10", JULY);
        completedEncounter("PK-2", "BN-1", "E11", SEPTEMBER);

        assertThat(encounters.findChronicConditions("BN-1", "COMPLETED"))
                .extracting(ChronicConditionRow::icd10Code).containsExactly("E11", "I10");
    }

    @Test
    @DisplayName("A patient with no completed visit, or none with a chronic diagnosis, has no chronic disease")
    void noChronicCondition() {
        completedEncounter("PK-1", "BN-1", "J00", JULY);

        assertThat(encounters.findChronicConditions("BN-1", "COMPLETED")).isEmpty();
        assertThat(encounters.findChronicConditions("BN-2", "COMPLETED")).isEmpty();
    }

    // ---------------- the list of visits ----------------

    @Test
    @DisplayName("The list has the completed visits of the patient only, the most recent first, with the doctor, "
            + "the department and the diagnosis")
    void listOfVisits() {
        completedEncounter("PK-1", "BN-1", "I10", JULY);
        completedEncounter("PK-2", "BN-1", "J00", SEPTEMBER);
        completedEncounter("PK-3", "BN-1", null, AUGUST);       // completed without a diagnosis
        openEncounter("PK-4", "BN-1", "I10", SEPTEMBER);        // still open
        completedEncounter("PK-5", "BN-2", "I10", SEPTEMBER);   // another patient

        Page<PatientEncounterRow> page = encounters.findPatientEncounters("BN-1", "COMPLETED", PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(PatientEncounterRow::encounterId)
                .containsExactly("PK-2", "PK-3", "PK-1");
        PatientEncounterRow first = page.getContent().get(0);
        assertThat(first.doctorName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(first.departmentName()).isEqualTo("Khoa Tim mạch");
        assertThat(first.icd10Code()).isEqualTo("J00");
        assertThat(first.diseaseName()).isEqualTo("Viêm mũi họng cấp");
        assertThat(first.examDateTime()).isEqualTo(SEPTEMBER);
        // a visit with no diagnosis is still listed
        assertThat(page.getContent().get(1).icd10Code()).isNull();
    }

    @Test
    @DisplayName("The list is paged and the total counts every completed visit")
    void listIsPaged() {
        completedEncounter("PK-1", "BN-1", "I10", JULY);
        completedEncounter("PK-2", "BN-1", "I10", AUGUST);
        completedEncounter("PK-3", "BN-1", "I10", SEPTEMBER);

        Page<PatientEncounterRow> second = encounters.findPatientEncounters("BN-1", "COMPLETED", PageRequest.of(1, 2));

        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getTotalPages()).isEqualTo(2);
        assertThat(second.getContent()).extracting(PatientEncounterRow::encounterId).containsExactly("PK-1");
    }

    @Test
    @DisplayName("One visit is read with its doctor, the doctor's department and the diagnosis")
    void visitForThePortal() {
        completedEncounter("PK-1", "BN-1", "I10", SEPTEMBER);

        Optional<ClinicalEncounter> found = encounters.findWithDoctorAndDiagnosisById("PK-1");

        assertThat(found).isPresent();
        ClinicalEncounter encounter = found.get();
        assertThat(encounter.getPatient().getPatientId()).isEqualTo("BN-1");
        assertThat(encounter.getDoctor().getFullName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(encounter.getDoctor().getDepartment().getDepartmentName()).isEqualTo("Khoa Tim mạch");
        assertThat(encounter.getFinalDiagnosis().getDiseaseNameVi()).isEqualTo("Bệnh tăng huyết áp vô căn (nguyên phát)");
        assertThat(encounter.getTreatmentConclusion()).isEqualTo("Tái khám sau 30 ngày");
        assertThat(encounters.findWithDoctorAndDiagnosisById("PK-404")).isEmpty();
    }

    // ---------------- prescriptions ----------------

    private void medication(String id, String name) {
        jdbc.update("INSERT INTO medication (medication_id, commercial_name, active_ingredient, dosage_strength, "
                + "unit_of_measure, administration_route) VALUES (?, ?, ?, '5mg', 'Viên', 'ORAL')", id, name, name);
    }

    private void prescription(String id, String encounter, String status, String parent, Instant at) {
        jdbc.update("INSERT INTO prescription (prescription_id, encounter_id, doctor_id, prescribed_date_time, "
                        + "doctor_instructions, status, parent_prescription_id, prescription_code) "
                        + "VALUES (?, ?, 'NV-1', ?, 'Hạn chế ăn mặn', ?, ?, ?)",
                id, encounter, Timestamp.from(at), status, parent, "DT-" + id);
    }

    private void prescriptionLine(String id, String prescription, String medication, int quantity) {
        jdbc.update("INSERT INTO prescription_detail (detail_id, prescription_id, medication_id, quantity, "
                + "dosage_instructions, usage_frequency, duration_days) "
                + "VALUES (?, ?, ?, ?, 'Uống sau ăn', '1 viên/ngày', 30)", id, prescription, medication, quantity);
    }

    @Test
    @DisplayName("Only the locked prescriptions that nothing replaced are current: a replaced one, a draft and a "
            + "cancelled one are left out, and a draft or cancelled replacement does not hide the one before it")
    void currentPrescriptions() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        openEncounter("PK-2", "BN-2", "I10", SEPTEMBER);
        prescription("P-OLD", "PK-1", "LOCKED", null, SEPTEMBER);                  // replaced below
        prescription("P-NEW", "PK-1", "LOCKED", "P-OLD", SEPTEMBER.plusSeconds(60));   // stands
        prescription("P-DRAFT", "PK-1", "DRAFT", "P-NEW", SEPTEMBER.plusSeconds(120));  // not issued yet
        prescription("P-CANCELLED", "PK-1", "CANCELLED", "P-NEW", SEPTEMBER.plusSeconds(180));
        prescription("P-OTHER", "PK-2", "DRAFT", null, SEPTEMBER);
        complete("PK-1", SEPTEMBER.plusSeconds(3600));
        complete("PK-2", SEPTEMBER.plusSeconds(3600));

        List<Prescription> current = prescriptions.findStandingByEncounterId("PK-1", "LOCKED");

        assertThat(current).extracting(Prescription::getPrescriptionId).containsExactly("P-NEW");
        assertThat(current.get(0).getPrescriptionCode()).isEqualTo("DT-P-NEW");
        assertThat(current.get(0).getDoctorInstructions()).isEqualTo("Hạn chế ăn mặn");
        assertThat(prescriptions.findStandingByEncounterId("PK-2", "LOCKED")).isEmpty();
    }

    @Test
    @DisplayName("A chain of replacements leaves only the last prescription, and a visit may keep several "
            + "prescriptions that replace nothing, in the order they were written")
    void replacementChain() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        prescription("P-A", "PK-1", "LOCKED", null, SEPTEMBER);
        prescription("P-B", "PK-1", "LOCKED", "P-A", SEPTEMBER.plusSeconds(60));
        prescription("P-C", "PK-1", "LOCKED", "P-B", SEPTEMBER.plusSeconds(120));
        prescription("P-SEPARATE", "PK-1", "LOCKED", null, SEPTEMBER.plusSeconds(30));
        complete("PK-1", SEPTEMBER.plusSeconds(3600));

        assertThat(prescriptions.findStandingByEncounterId("PK-1", "LOCKED"))
                .extracting(Prescription::getPrescriptionId).containsExactly("P-SEPARATE", "P-C");
    }

    @Test
    @DisplayName("Another visit's prescriptions are never returned")
    void prescriptionsOfAnotherVisit() {
        // a patient has one open visit at a time, so the second is opened once the first is completed
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        prescription("P-1", "PK-1", "LOCKED", null, SEPTEMBER);
        complete("PK-1", SEPTEMBER.plusSeconds(3600));
        openEncounter("PK-2", "BN-1", "I10", AUGUST);
        prescription("P-2", "PK-2", "LOCKED", null, AUGUST);
        complete("PK-2", AUGUST.plusSeconds(3600));

        assertThat(prescriptions.findStandingByEncounterId("PK-1", "LOCKED"))
                .extracting(Prescription::getPrescriptionId).containsExactly("P-1");
    }

    @Test
    @DisplayName("The medicines of prescriptions are read with their catalog entry, in the order they were prescribed")
    void medicines() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        medication("M-1", "Amlodipine");
        medication("M-2", "Losartan");
        prescription("P-1", "PK-1", "LOCKED", null, SEPTEMBER);
        prescription("P-2", "PK-1", "LOCKED", null, SEPTEMBER);
        prescriptionLine("D-2", "P-1", "M-2", 60);
        prescriptionLine("D-1", "P-1", "M-1", 30);
        prescriptionLine("D-3", "P-2", "M-1", 10);

        List<PrescriptionDetail> lines = prescriptionDetails.findByPrescriptionIds(List.of("P-1"));

        assertThat(lines).extracting(PrescriptionDetail::getDetailId).containsExactly("D-1", "D-2");
        assertThat(lines.get(0).getMedication().getCommercialName()).isEqualTo("Amlodipine");
        assertThat(lines.get(0).getMedication().getUnitOfMeasure()).isEqualTo("Viên");
        assertThat(lines.get(0).getQuantity()).isEqualTo(30);
    }

    // ---------------- paraclinical results ----------------

    private void service(String code, String name, String type) {
        jdbc.update("INSERT INTO paraclinical_service (service_code, service_name, service_type, "
                + "requires_media_attachment, is_active) VALUES (?, ?, ?, FALSE, TRUE)", code, name, type);
    }

    private void order(String id, String encounter) {
        jdbc.update("INSERT INTO paraclinical_order (order_id, encounter_id) VALUES (?, ?)", id, encounter);
    }

    /** A finished order the doctor has read, so that the visit may take another one (only one is open at a time). */
    private void acknowledgedOrder(String id, String encounter) {
        jdbc.update("INSERT INTO paraclinical_order (order_id, encounter_id, overall_status, acknowledged_at, "
                + "acknowledged_by) VALUES (?, ?, 'COMPLETED', now(), 'NV-1')", id, encounter);
    }

    private void line(String id, String order, String service, String type, String status, Instant completed) {
        jdbc.update("INSERT INTO paraclinical_order_detail (detail_id, order_id, service_code, service_type, "
                        + "detail_status, completed_time, qualitative_conclusion) VALUES (?, ?, ?, ?, ?, ?, ?)",
                id, order, service, type, status, completed == null ? null : Timestamp.from(completed), "Bình thường");
    }

    @Test
    @DisplayName("The results are the completed service lines of every order of the visit, in the order they were "
            + "completed; a line still waiting is left out")
    void completedResults() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        service("CDHA-XQ", "X-Quang ngực thẳng", "IMAGING");
        service("XN-CBC", "Công thức máu", "LABORATORY");
        service("XN-DH", "Đường huyết", "LABORATORY");
        order("O-1", "PK-1");
        line("L-2", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(600));
        line("L-1", "O-1", "CDHA-XQ", "IMAGING", "COMPLETED", SEPTEMBER.plusSeconds(300));
        line("L-3", "O-1", "XN-DH", "LABORATORY", "PENDING", null);
        complete("PK-1", SEPTEMBER.plusSeconds(3600));

        List<ParaclinicalOrderDetail> found = results.findResultsByEncounterIdAndStatus("PK-1", "COMPLETED");

        assertThat(found).extracting(ParaclinicalOrderDetail::getDetailId).containsExactly("L-1", "L-2");
        assertThat(found.get(0).getService().getServiceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(found.get(0).getQualitativeConclusion()).isEqualTo("Bình thường");
    }

    @Test
    @DisplayName("A visit with several orders returns the results of all of them, and none of another visit")
    void resultsOfSeveralOrders() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        openEncounter("PK-2", "BN-2", "I10", AUGUST);      // a visit of another patient: one open visit at a time
        service("XN-CBC", "Công thức máu", "LABORATORY");
        service("CDHA-XQ", "X-Quang ngực thẳng", "IMAGING");
        acknowledgedOrder("O-1", "PK-1");
        order("O-2", "PK-1");
        order("O-3", "PK-2");
        line("L-1", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(300));
        line("L-2", "O-2", "CDHA-XQ", "IMAGING", "COMPLETED", SEPTEMBER.plusSeconds(900));
        line("L-3", "O-3", "XN-CBC", "LABORATORY", "COMPLETED", AUGUST.plusSeconds(300));

        assertThat(results.findResultsByEncounterIdAndStatus("PK-1", "COMPLETED"))
                .extracting(ParaclinicalOrderDetail::getDetailId).containsExactly("L-1", "L-2");
    }

    // ---------------- inpatient admissions ----------------

    private void admission(String id, String patient, String status, Instant admitted, Instant discharged,
                           String icd10, String conclusion) {
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, discharge_date_time, "
                        + "admitting_department_code, admission_diagnosis, status, attending_doctor_id, icd10_code, "
                        + "discharge_conclusion) VALUES (?, ?, ?, ?, 'DEP_CARDIO', 'Viêm phổi', ?, 'NV-1', ?, ?)",
                id, "rec-" + patient, Timestamp.from(admitted), discharged == null ? null : Timestamp.from(discharged),
                status, icd10, conclusion);
    }

    @Test
    @DisplayName("The admissions are the discharged ones of the patient only, the most recently admitted first, with "
            + "the department, the ICD-10 diagnosis and the conclusion")
    void dischargedAdmissions() {
        admission("BA-1", "BN-1", "DISCHARGED", JULY, JULY.plusSeconds(86400 * 5), "I10", "Ổn định");
        admission("BA-2", "BN-1", "DISCHARGED", SEPTEMBER, SEPTEMBER.plusSeconds(86400 * 3), null, null);
        admission("BA-3", "BN-1", "UNDER_TREATMENT", AUGUST, null, "J00", null);   // still in treatment
        admission("BA-5", "BN-2", "DISCHARGED", SEPTEMBER, SEPTEMBER.plusSeconds(86400), "I10", "Đỡ"); // another patient

        Page<InpatientSummaryRow> page = inpatients.findPatientAdmissions("BN-1", "DISCHARGED", PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(2);
        assertThat(page.getContent()).extracting(InpatientSummaryRow::inpatientId).containsExactly("BA-2", "BA-1");
        InpatientSummaryRow older = page.getContent().get(1);
        assertThat(older.departmentName()).isEqualTo("Khoa Tim mạch");
        assertThat(older.admissionDateTime()).isEqualTo(JULY);
        assertThat(older.dischargeDateTime()).isEqualTo(JULY.plusSeconds(86400 * 5));
        assertThat(older.admissionDiagnosis()).isEqualTo("Viêm phổi");
        assertThat(older.icd10Code()).isEqualTo("I10");
        assertThat(older.diseaseName()).isEqualTo("Bệnh tăng huyết áp vô căn (nguyên phát)");
        assertThat(older.dischargeConclusion()).isEqualTo("Ổn định");
        // an admission with no ICD-10 code or conclusion is still listed
        assertThat(page.getContent().get(0).icd10Code()).isNull();
        assertThat(page.getContent().get(0).dischargeConclusion()).isNull();
    }

    @Test
    @DisplayName("An admission still waiting for a bed is not listed among the discharged ones")
    void admissionWaitingForBedIsNotListed() {
        // a patient has one open admission at most, so the waiting one gets a test of its own
        admission("BA-1", "BN-1", "DISCHARGED", JULY, JULY.plusSeconds(86400), "I10", "Ổn định");
        admission("BA-2", "BN-1", "INITIALIZED", AUGUST, null, null, null);

        Page<InpatientSummaryRow> page = inpatients.findPatientAdmissions("BN-1", "DISCHARGED", PageRequest.of(0, 10));

        assertThat(page.getContent()).extracting(InpatientSummaryRow::inpatientId).containsExactly("BA-1");
    }

    @Test
    @DisplayName("The admissions are paged and the total counts every discharged one")
    void admissionsArePaged() {
        admission("BA-1", "BN-1", "DISCHARGED", JULY, JULY.plusSeconds(3600), "I10", "Ổn định");
        admission("BA-2", "BN-1", "DISCHARGED", AUGUST, AUGUST.plusSeconds(3600), "I10", "Ổn định");
        admission("BA-3", "BN-1", "DISCHARGED", SEPTEMBER, SEPTEMBER.plusSeconds(3600), "I10", "Ổn định");

        Page<InpatientSummaryRow> second = inpatients.findPatientAdmissions("BN-1", "DISCHARGED", PageRequest.of(1, 2));

        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getTotalPages()).isEqualTo(2);
        assertThat(second.getContent()).extracting(InpatientSummaryRow::inpatientId).containsExactly("BA-1");
    }

    @Test
    @DisplayName("A patient with no admission gets an empty page")
    void noAdmissions() {
        admission("BA-1", "BN-2", "DISCHARGED", JULY, JULY.plusSeconds(3600), "I10", "Ổn định");

        assertThat(inpatients.findPatientAdmissions("BN-1", "DISCHARGED", PageRequest.of(0, 10)).getContent())
                .isEmpty();
    }

    // ---------------- the medicines taken now ----------------

    @Test
    @DisplayName("The lines to filter are those of issued prescriptions from completed visits that nothing replaced, "
            + "of the patient only, the most recently prescribed first")
    void currentMedicineLines() {
        medication("M-1", "Amlodipine");
        medication("M-2", "Losartan");
        // a patient has one open visit at a time, so each visit is completed before the next one is opened
        openEncounter("PK-1", "BN-1", "I10", AUGUST);
        prescription("P-OLD", "PK-1", "LOCKED", null, AUGUST);
        prescription("P-NEW", "PK-1", "LOCKED", "P-OLD", AUGUST.plusSeconds(60));          // replaces P-OLD
        prescription("P-DRAFT", "PK-1", "DRAFT", null, AUGUST);
        prescriptionLine("D-OLD", "P-OLD", "M-1", 30);
        prescriptionLine("D-NEW", "P-NEW", "M-1", 20);
        prescriptionLine("D-DRAFT", "P-DRAFT", "M-1", 10);
        complete("PK-1", AUGUST.plusSeconds(3600));
        openEncounter("PK-2", "BN-1", "I10", SEPTEMBER);
        prescription("P-2", "PK-2", "LOCKED", null, SEPTEMBER);
        prescriptionLine("D-2A", "P-2", "M-1", 30);
        prescriptionLine("D-2B", "P-2", "M-2", 60);
        complete("PK-2", SEPTEMBER.plusSeconds(3600));
        openEncounter("PK-3", "BN-1", "I10", SEPTEMBER);   // never completed
        prescription("P-3", "PK-3", "LOCKED", null, SEPTEMBER);
        prescriptionLine("D-3", "P-3", "M-1", 30);
        openEncounter("PK-4", "BN-2", "I10", SEPTEMBER);   // another patient
        prescription("P-4", "PK-4", "LOCKED", null, SEPTEMBER);
        prescriptionLine("D-4", "P-4", "M-1", 30);
        complete("PK-4", SEPTEMBER.plusSeconds(3600));

        List<PrescriptionDetail> lines = prescriptionDetails.findStandingByPatient("BN-1", "COMPLETED", "LOCKED");

        assertThat(lines).extracting(PrescriptionDetail::getDetailId).containsExactly("D-2A", "D-2B", "D-NEW");
        PrescriptionDetail first = lines.get(0);
        assertThat(first.getMedication().getCommercialName()).isEqualTo("Amlodipine");
        assertThat(first.getPrescription().getPrescriptionCode()).isEqualTo("DT-P-2");
        assertThat(first.getPrescription().getDoctor().getFullName()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(first.getPrescription().getEncounter().getEncounterId()).isEqualTo("PK-2");
        assertThat(first.getDurationDays()).isEqualTo(30);
    }

    @Test
    @DisplayName("A patient with no completed prescription has no line to filter")
    void noMedicineLines() {
        assertThat(prescriptionDetails.findStandingByPatient("BN-1", "COMPLETED", "LOCKED")).isEmpty();
    }

    // ---------------- paraclinical results the patient may see ----------------

    private void attachment(String id, String detail) {
        jdbc.update("INSERT INTO media_attachment (attachment_id, detail_id, original_file_name, stored_file_name, "
                + "file_path, mime_type, file_size_bytes) VALUES (?, ?, 'ecg.png', ?, ?, 'image/png', 20480)",
                id, detail, "stored-" + id, "dev/clinical/" + id);
    }

    @Test
    @DisplayName("The published results are the completed lines of orders the doctor confirmed, of the patient only, "
            + "the most recently completed first, with the order, the visit and the number of files")
    void publishedResults() {
        service("CDHA-XQ", "X-Quang ngực thẳng", "IMAGING");
        service("XN-CBC", "Công thức máu", "LABORATORY");
        service("XN-DH", "Đường huyết", "LABORATORY");
        // a patient has one open visit at a time, so the first visit is completed before the second is opened
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        acknowledgedOrder("O-1", "PK-1");                  // confirmed by the doctor
        // files are attached while the line is still being worked on: the database refuses them once it is completed
        line("L-XQ", "O-1", "CDHA-XQ", "IMAGING", "PROCESSING", null);
        attachment("att_1", "L-XQ");
        attachment("att_2", "L-XQ");
        jdbc.update("UPDATE paraclinical_order_detail SET detail_status = 'COMPLETED', completed_time = ? "
                + "WHERE detail_id = 'L-XQ'", Timestamp.from(SEPTEMBER.plusSeconds(600)));
        line("L-CBC", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(300));
        complete("PK-1", SEPTEMBER.plusSeconds(3600));
        openEncounter("PK-2", "BN-1", "I10", AUGUST);
        acknowledgedOrder("O-2", "PK-2");
        line("L-OLD", "O-2", "XN-DH", "LABORATORY", "COMPLETED", AUGUST.plusSeconds(300));
        openEncounter("PK-3", "BN-2", "I10", SEPTEMBER);   // another patient
        order("O-3", "PK-3");
        line("L-OTHER", "O-3", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER);

        Page<PatientResultRow> page = results.findPublishedByPatient("BN-1", "COMPLETED", PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getContent()).extracting(PatientResultRow::detailId).containsExactly("L-XQ", "L-CBC", "L-OLD");
        PatientResultRow first = page.getContent().get(0);
        assertThat(first.orderId()).isEqualTo("O-1");
        assertThat(first.serviceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(first.serviceType()).isEqualTo("IMAGING");
        assertThat(first.completedTime()).isEqualTo(SEPTEMBER.plusSeconds(600));
        assertThat(first.encounterId()).isEqualTo("PK-1");
        assertThat(first.attachmentCount()).isEqualTo(2);
        assertThat(page.getContent().get(1).attachmentCount()).isZero();
        // two lines of one order share its code
        assertThat(page.getContent().get(1).orderId()).isEqualTo("O-1");
    }

    @Test
    @DisplayName("A completed line in an order the doctor has not confirmed, and a line still waiting, are not published")
    void unpublishedResults() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        service("CDHA-XQ", "X-Quang ngực thẳng", "IMAGING");
        service("XN-CBC", "Công thức máu", "LABORATORY");
        order("O-1", "PK-1");                              // completed lines, but not confirmed
        line("L-1", "O-1", "CDHA-XQ", "IMAGING", "COMPLETED", SEPTEMBER);
        line("L-2", "O-1", "XN-CBC", "LABORATORY", "PENDING", null);

        assertThat(results.findPublishedByPatient("BN-1", "COMPLETED", PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("The published results are paged and the total counts every service line")
    void publishedResultsArePaged() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        service("XN-CBC", "Công thức máu", "LABORATORY");
        acknowledgedOrder("O-1", "PK-1");
        line("L-1", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(100));
        line("L-2", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(200));
        line("L-3", "O-1", "XN-CBC", "LABORATORY", "COMPLETED", SEPTEMBER.plusSeconds(300));

        Page<PatientResultRow> second = results.findPublishedByPatient("BN-1", "COMPLETED", PageRequest.of(1, 2));

        assertThat(second.getTotalElements()).isEqualTo(3);
        assertThat(second.getTotalPages()).isEqualTo(2);
        assertThat(second.getContent()).extracting(PatientResultRow::detailId).containsExactly("L-1");
    }

    @Test
    @DisplayName("One result is read with its service, its order, the doctor and the visit's patient; an unknown id is empty")
    void resultForThePortal() {
        openEncounter("PK-1", "BN-1", "I10", SEPTEMBER);
        service("CDHA-XQ", "X-Quang ngực thẳng", "IMAGING");
        acknowledgedOrder("O-1", "PK-1");
        line("L-1", "O-1", "CDHA-XQ", "IMAGING", "COMPLETED", SEPTEMBER);

        Optional<ParaclinicalOrderDetail> found = results.findWithOrderAndPatientById("L-1");

        assertThat(found).isPresent();
        ParaclinicalOrderDetail detail = found.get();
        assertThat(detail.getService().getServiceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(detail.getOrder().getOrderId()).isEqualTo("O-1");
        assertThat(detail.getOrder().getAcknowledgedAt()).isNotNull();
        assertThat(detail.getOrder().getOrderedBy()).isNull();   // the helper writes an order with no doctor
        assertThat(detail.getOrder().getEncounter().getPatient().getPatientId()).isEqualTo("BN-1");
        assertThat(detail.getQualitativeConclusion()).isEqualTo("Bình thường");
        assertThat(results.findWithOrderAndPatientById("L-404")).isEmpty();
    }
}
