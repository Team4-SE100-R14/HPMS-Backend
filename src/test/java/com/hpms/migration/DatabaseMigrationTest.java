package com.hpms.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.assertj.core.api.Assertions.assertThatNoException;

class DatabaseMigrationTest {

    @Test
    @DisplayName("Should successfully apply all Flyway migrations against PostgreSQL-compatible in-memory database")
    void shouldApplyAllMigrationsSuccessfully() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:migrationtest;DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE");
        dataSource.setUsername("sa");
        dataSource.setPassword("");

        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .cleanDisabled(false)
                .load();

        assertThatNoException().isThrownBy(() -> {
            var result = flyway.migrate();
            org.assertj.core.api.Assertions.assertThat(result.migrationsExecuted).isEqualTo(8);
        });
    }
}
