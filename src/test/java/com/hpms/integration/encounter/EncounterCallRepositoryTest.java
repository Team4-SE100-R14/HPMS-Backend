package com.hpms.integration.encounter;

import com.hpms.converter.PiiStringConverter;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import com.hpms.support.TestContainers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Calling a patient in against a real PostgreSQL and the migrated schema: the conditional update that settles two
 * doctors reaching for the same patient, and the rules of the database around it (a waiting visit may start, nothing
 * else may jump). A JPA slice (no web, no Redis): each test rolls back, except the one that needs real transactions.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, EncounterCallRepositoryTest.CipherConfig.class})
class EncounterCallRepositoryTest {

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

    private static final Instant CALLED_AT = Instant.parse("2026-11-25T02:15:42Z");

    @Autowired private ClinicalEncounterRepository encounters;
    @Autowired private MedicalStaffRepository staff;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactionManager;

    private void department(String code) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, is_active) "
                + "VALUES (?, 'Khoa Khám ngoại trú', 'OUTPATIENT', TRUE)", code);
    }

    private void doctor(String id, String department) {
        jdbc.update("INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, address, "
                + "role, department_code) VALUES (?, 'Bác sĩ', DATE '1980-01-01', 'MALE', '0900000001', 'Hà Nội', "
                + "'DOCTOR', ?)", id, department);
    }

    private void patient(String id) {
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "phone_number_hash, emergency_contact_name, emergency_contact_phone) "
                + "VALUES (?, 'Bệnh nhân', DATE '1985-08-15', 'MALE', '0900000000', ?, 'Người thân', '0900000009')",
                id, "hash-" + id);
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", "rec-" + id, id);
    }

    /** A visit in the given status; the ones that are under way have the doctor and the start time. */
    private void visit(String id, String patient, String department, int number, String status, String doctor) {
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                        + "chief_complaint, acuity_category, priority_level, department_code, queue_number, "
                        + "queue_date, status) VALUES (?, ?, ?, ?, ?, 'Sốt cao', 'NON_EMERGENCY', 2, ?, ?, "
                        + "DATE '2026-11-25', ?)",
                id, patient, "rec-" + patient, doctor, Timestamp.from(CALLED_AT.minusSeconds(900)), department, number,
                status);
    }

    private String column(String encounterId, String column) {
        return jdbc.queryForObject("SELECT " + column + "::text FROM clinical_encounter WHERE encounter_id = ?",
                String.class, encounterId);
    }

    private int startedBy(String encounterId, String doctorId) {
        MedicalStaff doctor = staff.getReferenceById(doctorId);
        return encounters.startExamination(encounterId, doctor, CALLED_AT, "WAITING", "IN_PROGRESS");
    }

    // ---------------- the conditional update ----------------

    @Test
    @DisplayName("A waiting visit starts: it goes in progress with the doctor and the time of the call, and keeps "
            + "its place in the queue")
    void waitingVisitStarts() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        patient("BN-1");
        visit("PK-1", "BN-1", "DEP_T", 3, "WAITING", null);

        int changed = startedBy("PK-1", "NV-A");

        assertThat(changed).isEqualTo(1);
        assertThat(column("PK-1", "status")).isEqualTo("IN_PROGRESS");
        assertThat(column("PK-1", "doctor_id")).isEqualTo("NV-A");
        assertThat(jdbc.queryForObject("SELECT started_at FROM clinical_encounter WHERE encounter_id = 'PK-1'",
                Timestamp.class).toInstant()).isEqualTo(CALLED_AT);
        assertThat(column("PK-1", "queue_number")).isEqualTo("3");
        assertThat(column("PK-1", "is_locked")).isEqualTo("false");
    }

    @Test
    @DisplayName("A second call for the same visit changes nothing and leaves the first doctor in place")
    void secondCallChangesNothing() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        doctor("NV-B", "DEP_T");
        patient("BN-1");
        visit("PK-1", "BN-1", "DEP_T", 3, "WAITING", null);

        assertThat(startedBy("PK-1", "NV-A")).isEqualTo(1);
        assertThat(startedBy("PK-1", "NV-B")).isZero();

        assertThat(column("PK-1", "doctor_id")).isEqualTo("NV-A");
    }

    @Test
    @DisplayName("A visit that is not waiting is never changed, whatever its status: nothing jumps over the "
            + "rules of the status")
    void onlyWaitingVisitsStart() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        doctor("NV-B", "DEP_T");
        patient("BN-1");
        patient("BN-2");
        visit("PK-1", "BN-1", "DEP_T", 1, "IN_PROGRESS", "NV-B");
        visit("PK-2", "BN-2", "DEP_T", 2, "AWAITING_LAB", "NV-B");

        assertThat(startedBy("PK-1", "NV-A")).isZero();
        assertThat(startedBy("PK-2", "NV-A")).isZero();
        assertThat(startedBy("PK-404", "NV-A")).isZero();

        assertThat(column("PK-1", "doctor_id")).isEqualTo("NV-B");
        assertThat(column("PK-2", "status")).isEqualTo("AWAITING_LAB");
    }

    // ---------------- one patient at a time ----------------

    @Test
    @DisplayName("A doctor is examining a patient only while one of their visits is in progress")
    void doctorIsExamining() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        doctor("NV-B", "DEP_T");
        patient("BN-1");
        patient("BN-2");
        visit("PK-1", "BN-1", "DEP_T", 1, "IN_PROGRESS", "NV-A");
        visit("PK-2", "BN-2", "DEP_T", 2, "AWAITING_LAB", "NV-B");

        assertThat(encounters.existsByDoctor_StaffIdAndStatus("NV-A", "IN_PROGRESS")).isTrue();
        // waiting for a laboratory result is not examining
        assertThat(encounters.existsByDoctor_StaffIdAndStatus("NV-B", "IN_PROGRESS")).isFalse();
        assertThat(encounters.existsByDoctor_StaffIdAndStatus("NV-C", "IN_PROGRESS")).isFalse();
    }

    @Test
    @DisplayName("The doctor's row can be locked and read, which is how one doctor's calls are made to run in turn")
    void doctorRowCanBeLocked() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");

        assertThat(staff.findByIdForUpdate("NV-A")).isPresent()
                .get().extracting(MedicalStaff::getFullName).isEqualTo("Bác sĩ");
        assertThat(staff.findByIdForUpdate("NV-404")).isEmpty();
    }

    // ---------------- two doctors at the same moment ----------------

    @Test
    @DisplayName("Doctors in separate transactions calling the same patient at once: exactly one gets the patient")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void onlyOneDoctorGetsThePatient() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String department = "DEP_" + suffix;
        String patient = "BN-" + suffix;
        String visit = "PK-" + suffix;
        int doctors = 6;
        List<String> doctorIds = new ArrayList<>();
        TransactionTemplate each = new TransactionTemplate(transactionManager);
        each.executeWithoutResult(status -> {
            department(department);
            patient(patient);
            visit(visit, patient, department, 1, "WAITING", null);
        });
        for (int i = 0; i < doctors; i++) {
            String id = "NV-" + suffix + "-" + i;
            doctorIds.add(id);
            each.executeWithoutResult(status -> doctor(id, department));
        }
        ExecutorService pool = Executors.newFixedThreadPool(doctors);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> results = new ArrayList<>();
            for (String doctorId : doctorIds) {
                results.add(pool.submit(() -> {
                    start.await();
                    return each.execute(status -> startedBy(visit, doctorId));
                }));
            }
            start.countDown();

            int winners = 0;
            for (Future<Integer> result : results) {
                winners += result.get(60, TimeUnit.SECONDS);
            }

            assertThat(winners).as("calls that got the patient").isEqualTo(1);
            assertThat(doctorIds).contains(column(visit, "doctor_id"));
            assertThat(column(visit, "status")).isEqualTo("IN_PROGRESS");
        } finally {
            pool.shutdownNow();
            each.executeWithoutResult(status -> {
                jdbc.update("DELETE FROM clinical_encounter WHERE encounter_id = ?", visit);
                jdbc.update("DELETE FROM health_record WHERE patient_id = ?", patient);
                jdbc.update("DELETE FROM patient WHERE patient_id = ?", patient);
                jdbc.update("DELETE FROM medical_staff WHERE department_code = ?", department);
                jdbc.update("DELETE FROM department WHERE department_code = ?", department);
            });
        }
    }
}
