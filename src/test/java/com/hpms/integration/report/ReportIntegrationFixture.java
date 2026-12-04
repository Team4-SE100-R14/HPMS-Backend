package com.hpms.integration.report;

import com.hpms.support.InpatientFixture;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/** Plain-SQL rows for the report tests: the cleaner empties every table, so each test builds what it reads. */
final class ReportIntegrationFixture {

    private final JdbcTemplate jdbc;
    private final InpatientFixture staffMaker;

    ReportIntegrationFixture(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.staffMaker = new InpatientFixture(jdbc);
    }

    void department(String code, String type) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", code, code + " name", type);
    }

    /** A patient with a health record; the patient code is the record's owner. */
    String patient(String gender, String dateOfBirth) {
        String id = "BN-26-" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "emergency_contact_name, emergency_contact_phone) VALUES (?, 'Test', CAST(? AS date), ?, ?, 'C', ?)",
                id, dateOfBirth, gender, "enc_" + UUID.randomUUID(), "enc_" + UUID.randomUUID());
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", "rec_" + id, id);
        return id;
    }

    /** A signed-off outpatient visit; {@code disposition} may be null. */
    void completedVisit(String patientId, String examAt, String disposition) {
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, exam_date_time, "
                + "chief_complaint, status, is_locked, completion_time, locked_at, disposition) "
                + "VALUES (?, ?, ?, CAST(? AS timestamptz), 'cough', 'COMPLETED', TRUE, CAST(? AS timestamptz), "
                + "CAST(? AS timestamptz), ?)",
                "enc_" + UUID.randomUUID(), patientId, "rec_" + patientId, examAt, examAt, examAt, disposition);
    }

    /** An inpatient record; {@code dischargedAt} null means the patient is still being treated. */
    String admission(String patientId, String ward, String admittedAt, String dischargedAt) {
        String id = "inp_" + UUID.randomUUID();
        String doctor = staffMaker.staff("DOCTOR")[1];
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admission_date_time, "
                + "discharge_date_time, admitting_department_code, admission_diagnosis, status, attending_doctor_id) "
                + "VALUES (?, ?, CAST(? AS timestamptz), CAST(? AS timestamptz), ?, 'dx', ?, ?)",
                id, "rec_" + patientId, admittedAt, dischargedAt, ward,
                dischargedAt == null ? "UNDER_TREATMENT" : "DISCHARGED", doctor);
        return id;
    }

    String bed(String ward, String status) {
        String id = "bed_" + UUID.randomUUID();
        jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, '101', ?, ?)",
                id, ward, status);
        return id;
    }

    void bedUsage(String inpatientId, String bedId, String startAt, String endAt, String reason) {
        jdbc.update("INSERT INTO bed_usage_history (history_id, inpatient_id, bed_id, start_time, end_time, "
                + "release_reason) VALUES (?, ?, ?, CAST(? AS timestamptz), CAST(? AS timestamptz), ?)",
                "his_" + UUID.randomUUID(), inpatientId, bedId, startAt, endAt, reason);
    }
}
