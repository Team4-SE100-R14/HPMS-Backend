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
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) VALUES (?, ?, ?, ?) "
                + "ON CONFLICT DO NOTHING", code, code + " name", type, "INPATIENT".equals(type));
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

    /** A user and staff profile of the role; returns {@code [userId, staffId]}. */
    String[] staff(String role) {
        return staffMaker.staff(role);
    }

    void icd(String code, String name) {
        jdbc.update("INSERT INTO icd10_diagnosis (icd10_code, disease_name_vi) VALUES (?, ?) ON CONFLICT DO NOTHING",
                code, name);
    }

    /** A signed-off visit with a final diagnosis ({@code icd} may be null) examined by {@code doctorStaffId}. */
    String diagnosedVisit(String patientId, String examAt, String icd, String doctorStaffId) {
        String id = "enc_" + UUID.randomUUID();
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, exam_date_time, "
                + "chief_complaint, status, is_locked, completion_time, locked_at, final_icd10_code) "
                + "VALUES (?, ?, ?, ?, CAST(? AS timestamptz), 'cough', 'COMPLETED', TRUE, CAST(? AS timestamptz), "
                + "CAST(? AS timestamptz), ?)", id, patientId, "rec_" + patientId, doctorStaffId, examAt, examAt,
                examAt, icd);
        return id;
    }

    /** Discharges and locks an inpatient record with its diagnosis. */
    void lockDischarge(String inpatientId, String icd) {
        jdbc.update("UPDATE inpatient_record SET locked_at = discharge_date_time, icd10_code = ? "
                + "WHERE inpatient_id = ?", icd, inpatientId);
    }

    /** A patient whose code is chosen by the test. */
    String patientWithCode(String code, String gender, String dateOfBirth) {
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "emergency_contact_name, emergency_contact_phone) VALUES (?, 'Test', CAST(? AS date), ?, ?, 'C', ?)",
                code, dateOfBirth, gender, "enc_" + UUID.randomUUID(), "enc_" + UUID.randomUUID());
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", "rec_" + code, code);
        return code;
    }

    /** A sheet of the encounter; a null value is a sign the sheet left out. Returns its id. */
    String sheet(String encounterId, String at, Integer systolic, Integer pulse) {
        String id = "vit_" + UUID.randomUUID();
        jdbc.update("INSERT INTO vital_signs_record (vitals_id, encounter_id, measurement_context, "
                + "recorded_date_time, systolic_bp, pulse_rate, consciousness_level) "
                + "VALUES (?, ?, 'TRIAGE', CAST(? AS timestamptz), ?, ?, 'A')", id, encounterId, at, systolic, pulse);
        return id;
    }

    void alertOn(String vitalsId) {
        jdbc.update("INSERT INTO medical_alert (alert_id, vitals_id, severity) VALUES (?, ?, 'RED')",
                "alt_" + UUID.randomUUID(), vitalsId);
    }

    /** An open (in progress, unlocked) encounter, where a prescription can still be written. */
    String openEncounter(String patientId, String doctorStaffId) {
        String id = "enc_" + UUID.randomUUID();
        jdbc.update("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, doctor_id, "
                + "chief_complaint, status) VALUES (?, ?, ?, ?, 'cough', 'IN_PROGRESS')",
                id, patientId, "rec_" + patientId, doctorStaffId);
        return id;
    }

    void medication(String id, String tradeName, String ingredient, String code) {
        jdbc.update("INSERT INTO medication (medication_id, commercial_name, active_ingredient, dosage_strength, "
                + "unit_of_measure, administration_route, medication_code) VALUES (?, ?, ?, '500', 'mg', 'Uống', ?)",
                id, tradeName, ingredient, code);
    }

    /** A prescription written straight in its final state, as the tests of the database do; returns its id. */
    String prescription(String encounterId, String doctorStaffId, String code, String status, String prescribedAt,
                        String parentId) {
        String id = "pre_" + UUID.randomUUID();
        jdbc.update("INSERT INTO prescription (prescription_id, encounter_id, doctor_id, prescribed_date_time, status, "
                + "prescription_code, parent_prescription_id) VALUES (?, ?, ?, CAST(? AS timestamptz), ?, ?, ?)",
                id, encounterId, doctorStaffId, prescribedAt, status, code, parentId);
        return id;
    }

    void line(String prescriptionId, String medicationId) {
        jdbc.update("INSERT INTO prescription_detail (detail_id, prescription_id, medication_id, quantity, "
                + "duration_days) VALUES (?, ?, ?, 10, 5)", "det_" + UUID.randomUUID(), prescriptionId, medicationId);
    }

    void safetyCheck(String prescriptionId, String doctorStaffId, String evaluatedAt, String decision,
                     String justification, String warningsJson) {
        jdbc.update("INSERT INTO medication_safety_check (check_id, prescription_id, doctor_id, "
                + "evaluation_date_time, system_decision, clinical_justification, warning_list_json) "
                + "VALUES (?, ?, ?, CAST(? AS timestamptz), ?, ?, CAST(? AS jsonb))",
                "chk_" + UUID.randomUUID(), prescriptionId, doctorStaffId, evaluatedAt, decision, justification,
                warningsJson);
    }

    void staffDepartment(String staffId, String department) {
        jdbc.update("INSERT INTO staff_department (id, department_code, staff_id) VALUES (?, ?, ?)",
                "sd_" + UUID.randomUUID(), department, staffId);
    }

    /** An audit row; {@code actorUserId} and {@code diffJson} may be null. Returns its id. */
    String audit(String actorUserId, String at, String action, String entity, String target, String outcome,
                 String diffJson) {
        String id = "log_" + UUID.randomUUID();
        jdbc.update("INSERT INTO system_audit_log (log_id, actor_id, action_timestamp, action_type, data_entity, "
                + "target_id, outcome, change_diff) VALUES (?, ?, CAST(? AS timestamptz), ?, ?, ?, ?, "
                + "CAST(? AS jsonb))", id, actorUserId, at, action, entity, target, outcome, diffJson);
        return id;
    }
}
