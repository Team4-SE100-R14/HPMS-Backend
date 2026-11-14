package com.hpms.integration;

import com.hpms.support.IntegrationTestCleaner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class IntegrationTestCleanerTest extends AbstractIntegrationTest {

    @Autowired private DataSource dataSource;
    @Autowired private StringRedisTemplate redis;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("Cleaning should empty every table and Redis but keep the Flyway history")
    void cleansDatabaseAndRedis() {
        jdbc.update("INSERT INTO user_account (user_id, username, password_hash, role) VALUES ('u_clean', 'u_clean', 'x', 'ADMIN')");
        jdbc.update("INSERT INTO code_sequence (sequence_key, last_value) VALUES ('ZZ-26', 5)");
        redis.opsForValue().set("hpms:test:key", "value");
        Integer migrations = jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class);

        new IntegrationTestCleaner(dataSource, redis).clean();

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM code_sequence", Integer.class)).isZero();
        assertThat(redis.hasKey("hpms:test:key")).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history", Integer.class))
                .isEqualTo(migrations).isPositive();
    }
}
