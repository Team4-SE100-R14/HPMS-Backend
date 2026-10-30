package com.hpms.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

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
            assertThat(result.migrationsExecuted).isEqualTo(8);
        });

        dataSource.destroy();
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
            assertThat(rs.getInt(1)).isEqualTo(5);
        } finally {
            dataSource.destroy();
        }
    }
}

