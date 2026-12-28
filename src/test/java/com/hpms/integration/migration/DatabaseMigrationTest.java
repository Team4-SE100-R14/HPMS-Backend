package com.hpms.integration.migration;

import com.hpms.support.TestContainers;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Flyway migrations against a real PostgreSQL. Each test migrates its own freshly created database inside the
 * shared container, so the schema is the one production gets and no test depends on another.
 */
class DatabaseMigrationTest {

    private static final int MIGRATION_COUNT = 55;

    /** Creates an empty database in the shared container and returns its JDBC URL. */
    private static String newDatabase() throws SQLException {
        var postgres = TestContainers.postgres();
        String name = "migration_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        return postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
    }

    private static Flyway flyway(String url) {
        var postgres = TestContainers.postgres();
        return Flyway.configure()
                .dataSource(url, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration")
                .load();
    }

    private static Connection connect(String url) throws SQLException {
        var postgres = TestContainers.postgres();
        return DriverManager.getConnection(url, postgres.getUsername(), postgres.getPassword());
    }

    @Test
    @DisplayName("Should apply all Flyway migrations against PostgreSQL")
    void shouldApplyAllMigrationsSuccessfully() throws Exception {
        var result = flyway(newDatabase()).migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(MIGRATION_COUNT);
    }

    @Test
    @DisplayName("Should enforce blind-index uniqueness and new audit actions")
    void shouldApplyAccountAndPiiSchemaChanges() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO user_account (user_id, username, password_hash, role) "
                    + "VALUES ('u1', 'u1', 'x', 'ADMIN')");

            // Forced password change defaults to off, so existing accounts keep working
            var rsFlag = stmt.executeQuery("SELECT must_change_password FROM user_account WHERE user_id = 'u1'");
            rsFlag.next();
            assertThat(rsFlag.getBoolean(1)).isFalse();

            // Code counters: one row per prefix and year
            stmt.execute("INSERT INTO code_sequence (sequence_key) VALUES ('NV-26')");
            assertThatThrownBy(() -> stmt.execute("INSERT INTO code_sequence (sequence_key) VALUES ('NV-26')"))
                    .isInstanceOf(SQLException.class);
            var rsSeq = stmt.executeQuery("SELECT last_value FROM code_sequence WHERE sequence_key = 'NV-26'");
            rsSeq.next();
            assertThat(rsSeq.getInt(1)).isZero();

            // Audit: UNMASK and RESET_MFA accepted, unknown actions still rejected
            stmt.execute("INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                    + "VALUES ('l1', 'u1', 'UNMASK', 'patient.pii', 'SUCCESS')");
            stmt.execute("INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                    + "VALUES ('l2', 'u1', 'RESET_MFA', 'auth.mfa', 'SUCCESS')");
            stmt.execute("INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                    + "VALUES ('l4', 'u1', 'TRIGGER_AI_REPORT', 'report.ai', 'SUCCESS')");
            assertThatThrownBy(() -> stmt.execute(
                    "INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                            + "VALUES ('l3', 'u1', 'BOGUS', 'x', 'SUCCESS')"))
                    .isInstanceOf(SQLException.class);

            // Staff blind indexes are unique; nulls (not yet backfilled) may repeat
            String staff = "INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, "
                    + "address, role, citizen_id_hash, phone_number_hash) VALUES ('%s', 'n', DATE '1990-01-01', "
                    + "'MALE', 'enc', 'a', 'DOCTOR', %s, %s)";
            stmt.execute(staff.formatted("st1", "'hashA'", "'hashP1'"));
            assertThatThrownBy(() -> stmt.execute(staff.formatted("st2", "'hashA'", "'hashP2'")))
                    .isInstanceOf(SQLException.class);
            stmt.execute(staff.formatted("st3", "NULL", "NULL"));
            stmt.execute(staff.formatted("st4", "NULL", "NULL"));
        }
    }

    @Test
    @DisplayName("Should keep the citizen ID unique per patient, allow a shared phone number and a missing address")
    void shouldApplyPatientSchemaChanges() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        String patient = "INSERT INTO patient (patient_id, full_name, full_name_search, date_of_birth, gender, "
                + "phone_number, phone_number_hash, citizen_id_hash, emergency_contact_name, "
                + "emergency_contact_phone, address) VALUES ('%s', 'Nguyễn A', 'nguyen a', DATE '1990-01-01', "
                + "'MALE', 'enc', 'samePhone', %s, 'B', 'enc', NULL)";
        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute(patient.formatted("p1", "'hashA'"));
            // the phone number may be shared, the citizen ID may not, and a patient needs no address
            stmt.execute(patient.formatted("p2", "'hashB'"));
            assertThatThrownBy(() -> stmt.execute(patient.formatted("p3", "'hashA'")))
                    .isInstanceOf(SQLException.class);
            stmt.execute(patient.formatted("p4", "NULL"));
            stmt.execute(patient.formatted("p5", "NULL"));
        }
    }

    @Test
    @DisplayName("Should keep existing rows, widen the address column and drop the partly hidden copies of PII")
    void shouldDropMaskedColumnsFromExistingData() throws Exception {
        String url = newDatabase();
        Flyway.configure().dataSource(url, TestContainers.postgres().getUsername(), TestContainers.postgres().getPassword())
                .locations("classpath:db/migration").target("20261111100000").load().migrate();
        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, phone_number, "
                    + "citizen_id_masked, phone_number_masked, emergency_contact_name, emergency_contact_phone, address) "
                    + "VALUES ('p1', 'Nguyen A', DATE '1990-01-01', 'MALE', 'enc', '079xxxxxx123', '090xxxx567', "
                    + "'B', 'enc', '24 Riverside Avenue')");
        }

        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            var columns = stmt.executeQuery("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_name IN ('patient', 'medical_staff') AND column_name LIKE '%masked%'");
            assertThat(columns.next()).as("no *_masked column is left").isFalse();

            var row = stmt.executeQuery("SELECT address FROM patient WHERE patient_id = 'p1'");
            row.next();
            assertThat(row.getString(1)).isEqualTo("24 Riverside Avenue");

            // room for the ciphertext of the longest allowed address
            stmt.execute("UPDATE patient SET address = '" + "x".repeat(500) + "' WHERE patient_id = 'p1'");
        }
    }

    @Test
    @DisplayName("The ICD-10 seed can run twice and holds the common chronic diseases, flagged as chronic")
    void shouldApplyIcd10SeedTwice() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            String icd10Seed = new String(getClass().getResourceAsStream("/db/seed/04_seed_icd10_diagnoses.sql")
                    .readAllBytes(), StandardCharsets.UTF_8);
            stmt.execute(icd10Seed);
            stmt.execute(icd10Seed);

            var total = stmt.executeQuery("SELECT COUNT(*) FROM icd10_diagnosis");
            total.next();
            assertThat(total.getInt(1)).isEqualTo(664);

            var chronic = stmt.executeQuery("SELECT COUNT(*) FROM icd10_diagnosis WHERE is_chronic_disease "
                    + "AND icd10_code IN ('I10', 'I20', 'I25', 'I50', 'E11', 'E14', 'E78', 'J44', 'J45', 'N18', 'G20', "
                    + "'G40', 'K74', 'M10')");
            chronic.next();
            assertThat(chronic.getInt(1)).isEqualTo(14);
        }
    }

    @Test
    @DisplayName("Should execute database seed scripts on top of the migrated schema")
    void shouldApplySeedsSuccessfully() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            var deptSeed = new String(getClass().getResourceAsStream("/db/seed/01_seed_departments.sql")
                    .readAllBytes(), StandardCharsets.UTF_8);
            stmt.execute(deptSeed);

            var accountSeed = new String(getClass().getResourceAsStream("/db/seed/02_seed_role_accounts.sql")
                    .readAllBytes(), StandardCharsets.UTF_8);
            stmt.execute(accountSeed);

            var rsDept = stmt.executeQuery("SELECT COUNT(*) FROM department");
            rsDept.next();
            assertThat(rsDept.getInt(1)).isEqualTo(4);

            var rs = stmt.executeQuery("SELECT COUNT(*) FROM user_account");
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(6);
        }
    }
    @Test
    @DisplayName("Should seed the vital sign thresholds and policy, and load the development seed files in order")
    void shouldSeedMonitoringData() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            var thresholds = stmt.executeQuery("SELECT count(*) FROM vital_threshold_config");
            thresholds.next();
            assertThat(thresholds.getInt(1)).isEqualTo(6);
            var spo2 = stmt.executeQuery("SELECT red_low_max, yellow_low_max FROM vital_threshold_config "
                    + "WHERE parameter_name = 'SPO2'");
            spo2.next();
            assertThat(spo2.getInt(1)).isEqualTo(91);
            assertThat(spo2.getInt(2)).isEqualTo(93);
            var policy = stmt.executeQuery("SELECT setting_value FROM monitoring_setting "
                    + "WHERE setting_key = 'ALERT_SUPPRESSION_MINUTES'");
            policy.next();
            assertThat(policy.getInt(1)).isEqualTo(15);

            for (String seed : new String[] {"01_seed_departments.sql", "02_seed_role_accounts.sql",
                    "06_seed_inpatient_fixtures.sql"}) {
                stmt.execute(new String(getClass().getResourceAsStream("/db/seed/" + seed).readAllBytes(),
                        StandardCharsets.UTF_8));
            }
            var admitted = stmt.executeQuery("SELECT count(*) FROM inpatient_record WHERE status = 'UNDER_TREATMENT'");
            admitted.next();
            assertThat(admitted.getInt(1)).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("Should enforce the three-state chk_bed_status constraint and reject PENDING_DISINFECTION")
    void shouldEnforceThreeStateBedStatus() throws Exception {
        String url = newDatabase();
        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO department (department_code, department_name, department_type) "
                    + "VALUES ('DEP_TEST', 'Test Inpatient', 'INPATIENT')");
            stmt.execute("INSERT INTO bed (bed_id, room_number, department_code, bed_status) "
                    + "VALUES ('B1', '101', 'DEP_TEST', 'AVAILABLE'), "
                    + "('B2', '101', 'DEP_TEST', 'OCCUPIED'), "
                    + "('B3', '101', 'DEP_TEST', 'MAINTENANCE')");
            assertThatThrownBy(() -> stmt.execute(
                    "INSERT INTO bed (bed_id, room_number, department_code, bed_status) "
                            + "VALUES ('B4', '101', 'DEP_TEST', 'PENDING_DISINFECTION')"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("Should backfill missing patient citizen_id values with unique 12-digit CCCDs while preserving existing ones")
    void shouldBackfillMissingPatientCitizenId() throws Exception {
        String url = newDatabase();
        Flyway.configure().dataSource(url, TestContainers.postgres().getUsername(), TestContainers.postgres().getPassword())
                .locations("classpath:db/migration").target("20261228213000").load().migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO patient (patient_id, full_name, date_of_birth, gender, citizen_id, phone_number, "
                    + "emergency_contact_name, emergency_contact_phone) VALUES "
                    + "('BN-26-8001', 'Has Cccd', DATE '1990-01-01', 'MALE', '079090000001', '0901000001', 'A', '0911000001'), "
                    + "('BN-26-8002', 'Missing One', DATE '1972-05-10', 'MALE', NULL, '0901000002', 'B', '0911000002'), "
                    + "('BN-26-8003', 'Missing Two', DATE '2003-08-20', 'FEMALE', '   ', '0901000003', 'C', '0911000003')");
        }

        flyway(url).migrate();

        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            var rs = stmt.executeQuery("SELECT patient_id, citizen_id FROM patient ORDER BY patient_id");
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("BN-26-8001");
            assertThat(rs.getString(2)).isEqualTo("079090000001");

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("BN-26-8002");
            assertThat(rs.getString(2)).isEqualTo("079072900001");

            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).isEqualTo("BN-26-8003");
            assertThat(rs.getString(2)).isEqualTo("079303900002");
        }
    }
}
