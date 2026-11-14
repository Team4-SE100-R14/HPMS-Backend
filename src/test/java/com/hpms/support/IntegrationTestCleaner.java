package com.hpms.support;

import org.springframework.data.redis.core.StringRedisTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Gives an integration test a clean database and a clean Redis: every table is emptied, except Flyway's own
 * history table, and every Redis key is deleted.
 *
 * <p>It works on its own autocommit JDBC connection, never on the connection of the test or of a test
 * transaction, so the truncation commits immediately and cannot be rolled back or hidden by an open
 * transaction. Reuse it from any test that needs a reset, not only from {@code AbstractIntegrationTest}.
 */
public class IntegrationTestCleaner {

    private static final String FLYWAY_HISTORY_TABLE = "flyway_schema_history";

    private final DataSource dataSource;
    private final StringRedisTemplate redis;
    private volatile String truncateStatement;

    public IntegrationTestCleaner(DataSource dataSource, StringRedisTemplate redis) {
        this.dataSource = dataSource;
        this.redis = redis;
    }

    public void clean() {
        truncateTables();
        flushRedis();
    }

    private void truncateTables() {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(true);
            statement.execute(truncateStatement(statement));
        } catch (SQLException e) {
            throw new IllegalStateException("Could not truncate the test database", e);
        }
    }

    /** The table list never changes while the tests run, so it is read once. */
    private String truncateStatement(Statement statement) throws SQLException {
        if (truncateStatement == null) {
            List<String> tables = new ArrayList<>();
            try (ResultSet result = statement.executeQuery(
                    "SELECT tablename FROM pg_tables WHERE schemaname = current_schema()")) {
                while (result.next()) {
                    String table = result.getString(1);
                    if (!FLYWAY_HISTORY_TABLE.equals(table)) {
                        tables.add("\"" + table + "\"");
                    }
                }
            }
            truncateStatement = "TRUNCATE TABLE " + String.join(", ", tables) + " RESTART IDENTITY CASCADE";
        }
        return truncateStatement;
    }

    private void flushRedis() {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }
}
