package com.hpms.integration;

import com.hpms.support.IntegrationTestCleaner;
import com.hpms.support.FakeObjectStorage;
import com.hpms.support.FakeStorageConfig;
import com.hpms.support.TestContainers;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;

/**
 * Base of every integration test: the full application against the same database and cache the application
 * runs on in production, a real PostgreSQL (Flyway migrations applied, Hibernate only validating the schema) and
 * a real Redis, both in Docker through Testcontainers.
 *
 * <p>The containers are started once per test JVM and shared (see {@link TestContainers}). All subclasses use the
 * same configuration, so Spring builds one application context and reuses it. After each test the database and Redis
 * are emptied, so no test sees data left by another, and tests need no {@code @Transactional} rollback.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(FakeStorageConfig.class)
public abstract class AbstractIntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    protected FakeObjectStorage storage;

    @DynamicPropertySource
    static void containerProperties(DynamicPropertyRegistry registry) {
        var postgres = TestContainers.postgres();
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // Keep each cached Spring test context small so multiple contexts never exhaust shared Postgres connections
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");

        var redis = TestContainers.redis();
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        // Redis is a shared, throw-away container: a pause in the test JVM must not look like an outage
        registry.add("spring.data.redis.timeout", () -> "5s");
        registry.add("spring.data.redis.connect-timeout", () -> "5s");
        // Saving a sheet waits for its evaluation, so a test sees the alert as soon as the response arrives and the
        // cleaner never truncates tables under a running evaluation
        registry.add("hpms.monitoring.evaluation-budget", () -> "30s");
        // The auto-lock runs only when a test calls it, never in the middle of another test
        registry.add("app.encounter.auto-lock.initial-delay", () -> "P1D");
    }

    @AfterEach
    void cleanDatabaseAndCache() {
        // Built per test from this test's own context: a test with its own bean overrides gets its own context
        new IntegrationTestCleaner(dataSource, redis).clean();
        storage.reset();
    }
}
