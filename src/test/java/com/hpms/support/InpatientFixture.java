package com.hpms.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

/**
 * Rows of an admitted patient for tests of the monitoring module, written with plain SQL so a test needs neither the
 * (not yet built) admission service nor the entities. Every call creates its own patient, record and bed, so tests
 * never share rows. Departments are created on first use because the cleaner empties every table.
 */
public final class InpatientFixture {

    public static final String WARD = "DEP_INPATIENT";

    private final JdbcTemplate jdbc;

    public InpatientFixture(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** An admitted patient and where they lie. */
    public record Admission(String inpatientId, String patientCode, String bedId, String doctorStaffId) {
    }

    /** A user with a staff profile of the given role; returns {@code [userId, staffId]}. */
    public String[] staff(String role) {
        String userId = "usr_" + UUID.randomUUID();
        String staffId = "stf_" + UUID.randomUUID();
        jdbc.update("INSERT INTO user_account (user_id, username, password_hash, role, is_active) "
                + "VALUES (?, ?, 'not-used', ?, TRUE)", userId, "u_" + UUID.randomUUID().toString().substring(0, 12), role);
        jdbc.update("INSERT INTO medical_staff (staff_id, account_id, full_name, date_of_birth, gender, phone_number, "
                        + "address, role) VALUES (?, ?, ?, DATE '1985-01-01', 'FEMALE', ?, '1 Test Street', ?)",
                staffId, userId, "Staff " + role, "enc_" + UUID.randomUUID(), role);
        return new String[] {userId, staffId};
    }

    /** An admission in the ward, in the given status, in a bed of its own. */
    public Admission admit(String status) {
        ensureWard();
        String doctorStaff = staff("DOCTOR")[1];
        String patientCode = "BN-26-" + UUID.randomUUID().toString().substring(0, 8);
        String recordId = "rec_" + patientCode;
        String bedId = "bed_" + UUID.randomUUID();
        String inpatientId = "inp_" + UUID.randomUUID();
        jdbc.update("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                + "emergency_contact_name, emergency_contact_phone) VALUES (?, 'Tran Van B', DATE '1968-02-11', "
                + "'MALE', ?, 'Contact', ?)", patientCode, "enc_" + UUID.randomUUID(), "enc_" + UUID.randomUUID());
        jdbc.update("INSERT INTO health_record (record_id, patient_id) VALUES (?, ?)", recordId, patientCode);
        jdbc.update("INSERT INTO bed (bed_id, room_number, department_code, bed_status) VALUES (?, '302', ?, 'OCCUPIED')",
                bedId, WARD);
        jdbc.update("INSERT INTO inpatient_record (inpatient_id, record_id, admitting_department_code, "
                        + "admission_diagnosis, status, attending_doctor_id, current_bed_id) "
                        + "VALUES (?, ?, ?, 'Test diagnosis', ?, ?, ?)",
                inpatientId, recordId, WARD, status, doctorStaff, bedId);
        return new Admission(inpatientId, patientCode, bedId, doctorStaff);
    }

    private void ensureWard() {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, has_beds) "
                + "VALUES (?, 'General Inpatient Ward', 'INPATIENT', TRUE) ON CONFLICT DO NOTHING", WARD);
    }
}
