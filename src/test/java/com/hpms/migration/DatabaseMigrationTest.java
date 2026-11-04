package com.hpms.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseMigrationTest {

    @Test
    @DisplayName("Should successfully apply all Flyway migrations against PostgreSQL-compatible in-memory database")
    void shouldApplyAllMigrationsSuccessfully() {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:migrationtest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        dataSource.setSuppressClose(true);

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();

        assertThatNoException().isThrownBy(() -> {
            var result = flyway.migrate();
            assertThat(result.migrationsExecuted).isEqualTo(15);
        });

        dataSource.destroy();
    }

    @Test
    @DisplayName("Should enforce blind-index uniqueness and new audit actions")
    void shouldApplyAccountAndPiiSchemaChanges() throws Exception {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:schematest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        dataSource.setSuppressClose(true);

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .cleanDisabled(false).load().migrate();

        try (var conn = dataSource.getConnection(); var stmt = conn.createStatement()) {
            stmt.execute("INSERT INTO user_account (user_id, username, password_hash, role) "
                    + "VALUES ('u1', 'u1', 'x', 'ADMIN')");

            // Forced password change defaults to off, so existing accounts keep working
            var rsFlag = stmt.executeQuery("SELECT must_change_password FROM user_account WHERE user_id = 'u1'");
            rsFlag.next();
            assertThat(rsFlag.getBoolean(1)).isFalse();

            // Code counters: one row per prefix and year
            stmt.execute("INSERT INTO code_sequence (sequence_key) VALUES ('NV-26')");
            assertThatThrownBy(() -> stmt.execute("INSERT INTO code_sequence (sequence_key) VALUES ('NV-26')"))
                    .isInstanceOf(java.sql.SQLException.class);
            var rsSeq = stmt.executeQuery("SELECT last_value FROM code_sequence WHERE sequence_key = 'NV-26'");
            rsSeq.next();
            assertThat(rsSeq.getInt(1)).isZero();

            // Audit: UNMASK and RESET_MFA accepted, unknown actions still rejected
            stmt.execute("INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                    + "VALUES ('l1', 'u1', 'UNMASK', 'patient.pii', 'SUCCESS')");
            stmt.execute("INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                    + "VALUES ('l2', 'u1', 'RESET_MFA', 'auth.mfa', 'SUCCESS')");
            assertThatThrownBy(() -> stmt.execute(
                    "INSERT INTO system_audit_log (log_id, actor_id, action_type, data_entity, outcome) "
                            + "VALUES ('l3', 'u1', 'BOGUS', 'x', 'SUCCESS')"))
                    .isInstanceOf(java.sql.SQLException.class);

            // Staff blind indexes are unique; nulls (not yet backfilled) may repeat
            String staff = "INSERT INTO medical_staff (staff_id, full_name, date_of_birth, gender, phone_number, "
                    + "address, role, citizen_id_hash, phone_number_hash) VALUES ('%s', 'n', DATE '1990-01-01', "
                    + "'MALE', 'enc', 'a', 'DOCTOR', %s, %s)";
            stmt.execute(staff.formatted("st1", "'hashA'", "'hashP1'"));
            assertThatThrownBy(() -> stmt.execute(staff.formatted("st2", "'hashA'", "'hashP2'")))
                    .isInstanceOf(java.sql.SQLException.class);
            stmt.execute(staff.formatted("st3", "NULL", "NULL"));
            stmt.execute(staff.formatted("st4", "NULL", "NULL"));
        } finally {
            dataSource.destroy();
        }
    }

    @Test
    @DisplayName("Should successfully execute database seed scripts on top of migrated schema")
    void shouldApplySeedsSuccessfully() throws Exception {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:seedtest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        dataSource.setUsername("sa");
        dataSource.setPassword("");
        dataSource.setSuppressClose(true);

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();

        flyway.migrate();

        try (var conn = dataSource.getConnection(); var stmt = conn.createStatement()) {
            var deptSeed = new String(getClass().getResourceAsStream("/db/seed/01_seed_departments.sql").readAllBytes(), StandardCharsets.UTF_8);
            stmt.execute(deptSeed);

            var accountSeed = new String(getClass().getResourceAsStream("/db/seed/02_seed_role_accounts.sql").readAllBytes(), StandardCharsets.UTF_8);
            stmt.execute(accountSeed);

            var rsDept = stmt.executeQuery("SELECT COUNT(*) FROM department");
            rsDept.next();
            assertThat(rsDept.getInt(1)).isEqualTo(5);

            var rs = stmt.executeQuery("SELECT COUNT(*) FROM user_account");
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(6);
        } finally {
            dataSource.destroy();
        }
    }
}
