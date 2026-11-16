package com.hpms.integration.migration;

import com.hpms.support.TestContainers;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The database side of the reception queue (UC-ADM-03) against a real PostgreSQL: the rules the schema itself
 * enforces, and the statement that hands out queue numbers. Plain JDBC on a freshly migrated database, so it needs
 * neither the application nor Redis.
 */
class EncounterQueueSchemaTest {

    private static final String NEXT_NUMBER = """
            INSERT INTO queue_counter (department_code, queue_date, last_number)
            VALUES (?, ?, 1)
            ON CONFLICT (department_code, queue_date)
            DO UPDATE SET last_number = queue_counter.last_number + 1
            RETURNING last_number
            """;

    private static String newMigratedDatabase() throws Exception {
        var postgres = TestContainers.postgres();
        String name = "queue_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + name + "$1");
        Flyway.configure().dataSource(url, postgres.getUsername(), postgres.getPassword())
                .locations("classpath:db/migration").load().migrate();
        try (Connection conn = connect(url); Statement stmt = conn.createStatement()) {
            stmt.execute(new String(EncounterQueueSchemaTest.class.getResourceAsStream("/db/seed/01_seed_departments.sql")
                    .readAllBytes(), StandardCharsets.UTF_8));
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

    private static void insertEncounter(Statement stmt, String id, String patient, String acuity, Integer priority,
                                        String department, Integer number, String day, String status)
            throws SQLException {
        stmt.execute("INSERT INTO clinical_encounter (encounter_id, patient_id, record_id, chief_complaint, "
                + "acuity_category, priority_level, department_code, queue_number, queue_date, status) VALUES ('"
                + id + "', '" + patient + "', 'rec_" + patient + "', 'Sốt cao', "
                + (acuity == null ? "NULL" : "'" + acuity + "'") + ", " + priority + ", "
                + (department == null ? "NULL" : "'" + department + "'") + ", " + number + ", "
                + (day == null ? "NULL" : "DATE '" + day + "'") + ", '" + status + "')");
    }

    // ---------------- what the schema accepts ----------------

    @Test
    @DisplayName("A visit is stored before any doctor is involved, in the queue of its department")
    void acceptsAVisitWithoutADoctor() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 1, "DEP_EMERGENCY", 1, "2026-11-17", "WAITING");
            insertEncounter(stmt, "PK-2", "p2", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-17", "WAITING");

            ResultSet rows = stmt.executeQuery("SELECT COUNT(*) FROM clinical_encounter WHERE doctor_id IS NULL");
            rows.next();
            assertThat(rows.getInt(1)).isEqualTo(2);
        }
    }

    // ---------------- classification ----------------

    @Test
    @DisplayName("Only priority 1 and 2 exist, an emergency is always 1 and anything else always 2")
    void enforcesTheBinaryClassification() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 3, "DEP_EMERGENCY", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-2", "p1", "EMERGENCY", 2, "DEP_EMERGENCY", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-3", "p1", "NON_EMERGENCY", 1, "DEP_OUTPATIENT", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-4", "p1", "URGENT", 1, "DEP_EMERGENCY", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("A classified visit must name its department")
    void aClassifiedVisitNamesItsDepartment() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 1, null, 1, "2026-11-17",
                    "WAITING")).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-2", "p1", "EMERGENCY", 1, "DEP_NOWHERE", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
        }
    }

    // ---------------- one open visit per patient ----------------

    @Test
    @DisplayName("A patient has one open visit at a time, and a new one is allowed once the first is completed")
    void oneOpenVisitPerPatient() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-17", "WAITING");

            for (String open : new String[]{"WAITING", "IN_PROGRESS", "AWAITING_LAB"}) {
                assertThatThrownBy(() -> insertEncounter(stmt, "PK-X-" + open, "p1", "EMERGENCY", 1,
                        "DEP_EMERGENCY", 1, "2026-11-17", open)).isInstanceOf(SQLException.class);
            }
            // another patient is not affected
            insertEncounter(stmt, "PK-2", "p2", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 2, "2026-11-17", "WAITING");

            stmt.execute("UPDATE clinical_encounter SET status = 'COMPLETED' WHERE encounter_id = 'PK-1'");
            insertEncounter(stmt, "PK-3", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 3, "2026-11-17", "WAITING");
        }
    }

    // ---------------- queue numbers ----------------

    @Test
    @DisplayName("A queue number is used once per department and day, and starts again on a new day")
    void queueNumbersAreUniquePerDepartmentAndDay() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-17", "WAITING");
            stmt.execute("UPDATE clinical_encounter SET status = 'COMPLETED' WHERE encounter_id = 'PK-1'");

            // same department, same day, same number
            assertThatThrownBy(() -> insertEncounter(stmt, "PK-2", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1,
                    "2026-11-17", "WAITING")).isInstanceOf(SQLException.class);
            // another day, another department: the number may repeat
            insertEncounter(stmt, "PK-3", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-18", "WAITING");
            stmt.execute("UPDATE clinical_encounter SET status = 'COMPLETED' WHERE encounter_id = 'PK-3'");
            insertEncounter(stmt, "PK-4", "p1", "EMERGENCY", 1, "DEP_EMERGENCY", 1, "2026-11-18", "WAITING");
        }
    }

    @Test
    @DisplayName("The counter statement hands out 1, 2, 3 for a department and day, and counts each separately")
    void counterStatementCountsPerDepartmentAndDay() throws Exception {
        try (Connection conn = connect(newMigratedDatabase())) {
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(1);
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(2);
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(3);
            assertThat(next(conn, "DEP_EMERGENCY", "2026-11-17")).isEqualTo(1);
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-18")).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("Many receptionists taking a number at the same moment each get a different one, with no gap")
    void counterIsSafeUnderConcurrency() throws Exception {
        String url = newMigratedDatabase();
        int threads = 12;
        int perThread = 10;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<List<Integer>>> results = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                results.add(pool.submit(() -> {
                    List<Integer> mine = new ArrayList<>();
                    try (Connection conn = connect(url)) {
                        conn.setAutoCommit(false);
                        start.await();
                        for (int i = 0; i < perThread; i++) {
                            mine.add(next(conn, "DEP_OUTPATIENT", "2026-11-17"));
                            conn.commit();   // each number in its own transaction, like each reception
                        }
                    }
                    return mine;
                }));
            }
            start.countDown();

            List<Integer> all = new ArrayList<>();
            for (Future<List<Integer>> result : results) {
                all.addAll(result.get());
            }
            Collections.sort(all);
            assertThat(all).hasSize(threads * perThread).doesNotHaveDuplicates();
            assertThat(all.get(0)).isEqualTo(1);
            assertThat(all.get(all.size() - 1)).isEqualTo(threads * perThread);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("A number taken by a transaction that rolls back is given out again")
    void aRolledBackNumberIsGivenOutAgain() throws Exception {
        try (Connection conn = connect(newMigratedDatabase())) {
            conn.setAutoCommit(false);
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(1);
            conn.commit();
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(2);
            conn.rollback();
            assertThat(next(conn, "DEP_OUTPATIENT", "2026-11-17")).isEqualTo(2);
        }
    }

    private static int next(Connection conn, String department, String day) throws SQLException {
        try (PreparedStatement statement = conn.prepareStatement(NEXT_NUMBER)) {
            statement.setString(1, department);
            statement.setDate(2, java.sql.Date.valueOf(day));
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        }
    }

    // ---------------- code red ----------------

    @Test
    @DisplayName("Patients and visits are ordinary until marked: both flags default to false")
    void codeRedFlagsDefaultToFalse() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-17", "WAITING");

            ResultSet patient = stmt.executeQuery("SELECT is_temporary FROM patient WHERE patient_id = 'p1'");
            patient.next();
            assertThat(patient.getBoolean(1)).isFalse();
            ResultSet encounter = stmt.executeQuery("SELECT is_code_red FROM clinical_encounter WHERE encounter_id = 'PK-1'");
            encounter.next();
            assertThat(encounter.getBoolean(1)).isFalse();
        }
    }

    @Test
    @DisplayName("A Code Red visit is always an emergency visit")
    void aCodeRedVisitIsAnEmergency() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 1, "DEP_EMERGENCY", 1, "2026-11-17", "COMPLETED");
            stmt.execute("UPDATE clinical_encounter SET is_code_red = TRUE WHERE encounter_id = 'PK-1'");

            insertEncounter(stmt, "PK-2", "p2", "NON_EMERGENCY", 2, "DEP_OUTPATIENT", 1, "2026-11-17", "WAITING");
            assertThatThrownBy(() -> stmt.execute(
                    "UPDATE clinical_encounter SET is_code_red = TRUE WHERE encounter_id = 'PK-2'"))
                    .isInstanceOf(SQLException.class);
        }
    }

    // ---------------- indexes follow the queries ----------------

    private static String plan(Statement stmt, String query) throws SQLException {
        StringBuilder plan = new StringBuilder();
        try (ResultSet rows = stmt.executeQuery("EXPLAIN " + query)) {
            while (rows.next()) {
                plan.append(rows.getString(1)).append('\n');
            }
        }
        return plan.toString();
    }

    @Test
    @DisplayName("The queue query, in the order the queue is called, can be answered from idx_encounter_queue")
    void theQueueIndexMatchesTheQueueQuery() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 1, "DEP_EMERGENCY", 1, "2026-11-17", "WAITING");
            // tables this small are read in full whatever the indexes; switching that off shows which index fits
            stmt.execute("SET enable_seqscan = off");

            String plan = plan(stmt, "SELECT encounter_id FROM clinical_encounter WHERE department_code = 'DEP_EMERGENCY' "
                    + "AND status = 'WAITING' ORDER BY is_code_red DESC, priority_level, queue_date, queue_number");

            assertThat(plan).contains("idx_encounter_queue");
            assertThat(plan).doesNotContain("Sort");
        }
    }

    @Test
    @DisplayName("The list of Code Red visits, oldest first, can be answered from idx_encounter_code_red")
    void theCodeRedIndexMatchesTheList() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement()) {
            insertEncounter(stmt, "PK-1", "p1", "EMERGENCY", 1, "DEP_EMERGENCY", 1, "2026-11-17", "WAITING");
            stmt.execute("UPDATE clinical_encounter SET is_code_red = TRUE");
            // a bitmap scan would need a sort; with it off, the planner shows whether the index can give the order
            stmt.execute("SET enable_seqscan = off");
            stmt.execute("SET enable_bitmapscan = off");

            String plan = plan(stmt, "SELECT encounter_id FROM clinical_encounter WHERE is_code_red "
                    + "ORDER BY created_at, encounter_id");

            assertThat(plan).contains("idx_encounter_code_red");
            assertThat(plan).doesNotContain("Sort");
        }
    }

    @Test
    @DisplayName("The indexes hold only the rows they serve: waiting visits and Code Red visits")
    void theIndexesArePartial() throws Exception {
        try (Connection conn = connect(newMigratedDatabase()); Statement stmt = conn.createStatement();
             ResultSet rows = stmt.executeQuery("SELECT indexname, indexdef FROM pg_indexes "
                     + "WHERE tablename = 'clinical_encounter' AND indexname IN ('idx_encounter_queue', "
                     + "'idx_encounter_code_red')")) {
            int found = 0;
            while (rows.next()) {
                found++;
                assertThat(rows.getString("indexdef")).contains("WHERE");
            }
            assertThat(found).isEqualTo(2);
        }
    }
}
