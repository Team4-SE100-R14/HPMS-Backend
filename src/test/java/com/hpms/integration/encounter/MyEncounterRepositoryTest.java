package com.hpms.integration.encounter;

import com.hpms.converter.PiiStringConverter;
import com.hpms.repository.consultation.ClinicalEncounterRepository;
import com.hpms.repository.consultation.MyEncounterRow;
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

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The visits a doctor has open, read against a real PostgreSQL and the migrated schema: whose visits they are, which
 * statuses count and the order they come in. A JPA slice (no web, no Redis): each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({PiiStringConverter.class, MyEncounterRepositoryTest.CipherConfig.class})
class MyEncounterRepositoryTest {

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

    private static final Set<String> OPEN = Set.of("IN_PROGRESS", "AWAITING_LAB");
    private static final Instant T0 = Instant.parse("2026-11-26T01:00:00Z");

    @Autowired private ClinicalEncounterRepository encounters;
    @Autowired private JdbcTemplate jdbc;

    private void department(String code) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, is_active) "
                + "VALUES (?, 'Khoa Khám ngoại trú', 'OUTPATIENT', TRUE)", code);
    }

    private void doctor(String id, String department) {
        jdbc.update("INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, address, "
                + "role, department_code) VALUES (?, 'Bác sĩ', DATE '1980-01-01', 'MALE', '0900000001', 'Hà Nội', "
                + "'DOCTOR', ?)", id, department);
    }

    private void patient(String id, String name) {
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "phone_number_hash, emergency_contact_name, emergency_contact_phone) "
                + "VALUES (?, ?, DATE '1985-08-15', 'MALE', '0900000000', ?, 'Người thân', '0900000009')",
                id, name, "hash-" + id);
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", "rec-" + id, id);
    }

    /** A visit in the given status; the ones under way have a doctor and the time the patient was called in. */
    private void visit(String id, String patient, String department, int number, String status, String doctor,
                       Instant startedAt) {
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                        + "chief_complaint, acuity_category, priority_level, department_code, queue_number, "
                        + "queue_date, status, started_at) VALUES (?, ?, ?, ?, ?, 'Sốt cao', 'NON_EMERGENCY', 2, ?, "
                        + "?, DATE '2026-11-26', ?, ?)",
                id, patient, "rec-" + patient, doctor, Timestamp.from(T0), department, number, status,
                startedAt == null ? null : Timestamp.from(startedAt));
    }

    private void completedVisit(String id, String patient, String department, int number, String doctor) {
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                        + "chief_complaint, acuity_category, priority_level, department_code, queue_number, "
                        + "queue_date, status, started_at, is_locked, completion_time, locked_at) "
                        + "VALUES (?, ?, ?, ?, ?, 'Sốt cao', 'NON_EMERGENCY', 2, ?, ?, DATE '2026-11-26', "
                        + "'COMPLETED', ?, TRUE, ?, ?)",
                id, patient, "rec-" + patient, doctor, Timestamp.from(T0), department, number,
                Timestamp.from(T0.plusSeconds(60)), Timestamp.from(T0.plusSeconds(600)),
                Timestamp.from(T0.plusSeconds(600)));
    }

    @Test
    @DisplayName("The doctor's visits in progress come first, then the ones awaiting results, each by the time the "
            + "patient was called in")
    void orderOfTheList() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        for (int i = 1; i <= 4; i++) {
            patient("BN-" + i, "Bệnh nhân " + i);
        }
        visit("PK-1", "BN-1", "DEP_T", 1, "AWAITING_LAB", "NV-A", T0.plusSeconds(60));
        visit("PK-2", "BN-2", "DEP_T", 2, "AWAITING_LAB", "NV-A", T0.plusSeconds(30));
        visit("PK-3", "BN-3", "DEP_T", 3, "IN_PROGRESS", "NV-A", T0.plusSeconds(600));

        List<MyEncounterRow> rows = encounters.findOpenOfDoctor("NV-A", OPEN);

        assertThat(rows).extracting(MyEncounterRow::encounterId).containsExactly("PK-3", "PK-2", "PK-1");
    }

    @Test
    @DisplayName("Visits of other doctors, waiting visits and completed visits are not read")
    void onlyTheDoctorsOwnOpenVisits() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        doctor("NV-B", "DEP_T");
        for (int i = 1; i <= 4; i++) {
            patient("BN-" + i, "Bệnh nhân " + i);
        }
        visit("PK-1", "BN-1", "DEP_T", 1, "IN_PROGRESS", "NV-A", T0);
        visit("PK-2", "BN-2", "DEP_T", 2, "IN_PROGRESS", "NV-B", T0);
        visit("PK-3", "BN-3", "DEP_T", 3, "WAITING", null, null);
        completedVisit("PK-4", "BN-4", "DEP_T", 4, "NV-A");

        assertThat(encounters.findOpenOfDoctor("NV-A", OPEN)).extracting(MyEncounterRow::encounterId)
                .containsExactly("PK-1");
        assertThat(encounters.findOpenOfDoctor("NV-B", OPEN)).extracting(MyEncounterRow::encounterId)
                .containsExactly("PK-2");
        assertThat(encounters.findOpenOfDoctor("NV-C", OPEN)).isEmpty();
    }

    @Test
    @DisplayName("A row carries the patient, the queue number, the department and the time of the call")
    void rowContent() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        patient("BN-1", "Nguyễn Văn An");
        visit("PK-1", "BN-1", "DEP_T", 7, "IN_PROGRESS", "NV-A", T0.plusSeconds(90));

        MyEncounterRow row = encounters.findOpenOfDoctor("NV-A", OPEN).get(0);

        assertThat(row.encounterId()).isEqualTo("PK-1");
        assertThat(row.status()).isEqualTo("IN_PROGRESS");
        assertThat(row.patientId()).isEqualTo("BN-1");
        assertThat(row.patientName()).isEqualTo("Nguyễn Văn An");
        assertThat(row.patientDateOfBirth()).hasToString("1985-08-15");
        assertThat(row.patientGender()).isEqualTo("MALE");
        assertThat(row.chiefComplaint()).isEqualTo("Sốt cao");
        assertThat(row.queueNumber()).isEqualTo(7);
        assertThat(row.departmentCode()).isEqualTo("DEP_T");
        assertThat(row.startedAt()).isEqualTo(T0.plusSeconds(90));
    }

    @Test
    @DisplayName("A visit under way from before the start time was recorded is still listed, after the others")
    void visitWithoutStartTime() {
        department("DEP_T");
        doctor("NV-A", "DEP_T");
        patient("BN-1", "Bệnh nhân 1");
        patient("BN-2", "Bệnh nhân 2");
        visit("PK-1", "BN-1", "DEP_T", 1, "IN_PROGRESS", "NV-A", null);
        visit("PK-2", "BN-2", "DEP_T", 2, "AWAITING_LAB", "NV-A", T0);

        List<MyEncounterRow> rows = encounters.findOpenOfDoctor("NV-A", OPEN);

        assertThat(rows).extracting(MyEncounterRow::encounterId).containsExactly("PK-1", "PK-2");
        assertThat(rows.get(0).startedAt()).isNull();
    }
}
