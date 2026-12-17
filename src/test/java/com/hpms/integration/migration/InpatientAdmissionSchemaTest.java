package com.hpms.integration.migration;

import com.hpms.support.TestContainers;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The rules the schema enforces for admitting a patient, against a real PostgreSQL: one open inpatient record per
 * patient, one admission per encounter, the length of the admission diagnosis and the idempotency columns. Plain
 * JDBC on a freshly migrated database, so it needs neither the application nor Redis.
 */
class InpatientAdmissionSchemaTest {

    private static final String DOCTOR = "stf_doctor_test";
    private static final String WARD = "DEP_INPATIENT";

    // ------------------------------------------------------------------
    // One open record per patient
    // ------------------------------------------------------------------

    @Test
    @DisplayName("A patient has at most one open record: a second INITIALIZED or UNDER_TREATMENT one is refused")
    void onlyOneOpenRecordPerPatient() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            insertRecord(stmt, "BA-26-0001", "p1", "INITIALIZED", null);

            assertThatThrownBy(() -> insertRecord(stmt, "BA-26-0002", "p1", "UNDER_TREATMENT", null))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_inpatient_one_open_per_record");
            assertThatThrownBy(() -> insertRecord(stmt, "BA-26-0003", "p1", "INITIALIZED", null))
                    .isInstanceOf(SQLException.class);

            // another patient is not affected
            insertRecord(stmt, "BA-26-0004", "p2", "INITIALIZED", null);
        }
    }

    @Test
    @DisplayName("Once the open record is discharged, the patient can be admitted again")
    void newAdmissionAfterDischarge() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            insertRecord(stmt, "BA-26-0001", "p1", "UNDER_TREATMENT", null);
            stmt.execute("UPDATE inpatient_record SET status = 'DISCHARGED', discharge_date_time = now() "
                    + "WHERE inpatient_id = 'BA-26-0001'");

            insertRecord(stmt, "BA-26-0002", "p1", "INITIALIZED", null);

            assertThat(count(stmt, "SELECT count(*) FROM inpatient_record WHERE record_id = 'rec_p1'")).isEqualTo(2);
        }
    }

    // ------------------------------------------------------------------
    // Link to the source encounter
    // ------------------------------------------------------------------

    @Test
    @DisplayName("An encounter admits at most once, and must exist")
    void sourceEncounterIsUniqueAndMustExist() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-26-0001", "p1");
            insertRecord(stmt, "BA-26-0001", "p1", "INITIALIZED", "PK-26-0001");

            assertThatThrownBy(() -> insertRecord(stmt, "BA-26-0002", "p2", "INITIALIZED", "PK-26-0001"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("uq_inpatient_source_encounter");
            assertThatThrownBy(() -> insertRecord(stmt, "BA-26-0003", "p2", "INITIALIZED", "PK-NONE"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("fk_inpatient_source_encounter");
        }
    }

    @Test
    @DisplayName("Records without a source encounter, like the ones created before, are still accepted")
    void recordWithoutSourceEncounter() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            insertRecord(stmt, "BA-26-0001", "p1", "DISCHARGED", null);
            insertRecord(stmt, "BA-26-0002", "p2", "INITIALIZED", null);

            assertThat(count(stmt, "SELECT count(*) FROM inpatient_record WHERE source_encounter_id IS NULL"))
                    .isEqualTo(2);
        }
    }

    // ------------------------------------------------------------------
    // Columns
    // ------------------------------------------------------------------

    @Test
    @DisplayName("The admission diagnosis takes 500 characters and refuses 501")
    void admissionDiagnosisLength() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            insertRecord(stmt, "BA-26-0001", "p1", "INITIALIZED", null, "x".repeat(500));

            assertThatThrownBy(() -> insertRecord(stmt, "BA-26-0002", "p2", "INITIALIZED", null, "x".repeat(501)))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("An idempotency key is stored only together with the fingerprint of its request")
    void idempotencyKeyNeedsFingerprint() throws Exception {
        try (Connection conn = connect(newDatabase()); Statement stmt = conn.createStatement()) {
            String keyOnly = "INSERT INTO inpatient_record (inpatient_id, record_id, admitting_department_code, "
                    + "admission_diagnosis, status, attending_doctor_id, idempotency_key) VALUES ('BA-26-0001', "
                    + "'rec_p1', '" + WARD + "', 'Viêm phổi', 'INITIALIZED', '" + DOCTOR + "', 'key-0123456789abcdef')";
            assertThatThrownBy(() -> stmt.execute(keyOnly))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("chk_inpatient_idempotency_pair");

            stmt.execute("INSERT INTO inpatient_record (inpatient_id, record_id, admitting_department_code, "
                    + "admission_diagnosis, status, attending_doctor_id, idempotency_key, request_fingerprint) "
                    + "VALUES ('BA-26-0002', 'rec_p1', '" + WARD + "', 'Viêm phổi', 'INITIALIZED', '" + DOCTOR
                    + "', 'key-0123456789abcdef', '" + "a".repeat(64) + "')");
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** A new, fully migrated database in the shared container, with the departments, a doctor and two patients. */
    private static String newDatabase() throws Exception {
        var postgres = TestContainers.postgres();
        String name = "admission_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        var configuration = Flyway.configure().dataSource(url, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration");
        configuration.load().migrate();
        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute(new String(InpatientAdmissionSchemaTest.class
                    .getResourceAsStream("/db/seed/01_seed_departments.sql").readAllBytes(), StandardCharsets.UTF_8));
            stmt.execute("INSERT INTO user_account (user_id, username, password_hash, role, is_active) "
                    + "VALUES ('usr_doctor_test', 'doctor_test', 'not-used', 'DOCTOR', TRUE)");
            stmt.execute("INSERT INTO medical_staff (staff_id, account_id, full_name, date_of_birth, gender, "
                    + "phone_number, address, role) VALUES ('" + DOCTOR + "', 'usr_doctor_test', 'BS. Test', "
                    + "DATE '1980-01-01', 'MALE', 'enc_phone', 'enc_address', 'DOCTOR')");
            for (String patient : new String[]{"p1", "p2"}) {
                stmt.execute("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                        + "emergency_contact_name, emergency_contact_phone) VALUES ('" + patient
                        + "', 'Nguyen A', DATE '1990-01-01', 'MALE', 'enc', 'B', 'enc')");
                stmt.execute("INSERT INTO health_record (record_id, patient_id) VALUES ('rec_" + patient + "', '"
                        + patient + "')");
            }
        }
        return url;
    }

    private static Connection connect(String url) throws SQLException {
        var postgres = TestContainers.postgres();
        return DriverManager.getConnection(url, postgres.getUsername(), postgres.getPassword());
    }

    private static void insertRecord(Statement stmt, String inpatientId, String patient, String status,
                                     String sourceEncounterId) throws SQLException {
        insertRecord(stmt, inpatientId, patient, status, sourceEncounterId, "Viêm phổi cộng đồng");
    }

    private static void insertRecord(Statement stmt, String inpatientId, String patient, String status,
                                     String sourceEncounterId, String diagnosis) throws SQLException {
        String discharge = "DISCHARGED".equals(status) ? "now()" : "NULL";
        // the column is only named when it is set, so this also inserts into a database migrated before it existed
        String sourceColumn = sourceEncounterId == null ? "" : ", source_encounter_id";
        String sourceValue = sourceEncounterId == null ? "" : ", '" + sourceEncounterId + "'";
        stmt.execute("INSERT INTO inpatient_record (inpatient_id, record_id, admitting_department_code, "
                + "admission_diagnosis, status, attending_doctor_id, discharge_date_time" + sourceColumn + ") "
                + "VALUES ('" + inpatientId + "', 'rec_" + patient + "', '" + WARD + "', '" + diagnosis + "', '"
                + status + "', '" + DOCTOR + "', " + discharge + sourceValue + ")");
    }

    private static void insertEncounter(Statement stmt, String encounterId, String patient) throws SQLException {
        stmt.execute("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, chief_complaint, "
                + "acuity_category, priority_level, department_code, queue_number, queue_date, status) VALUES ('"
                + encounterId + "', '" + patient + "', 'rec_" + patient + "', 'Sốt cao', 'NON_EMERGENCY', 2, "
                + "'DEP_OUTPATIENT', 1, CURRENT_DATE, 'WAITING')");
    }

    private static int count(Statement stmt, String sql) throws SQLException {
        try (ResultSet result = stmt.executeQuery(sql)) {
            result.next();
            return result.getInt(1);
        }
    }
}
