package com.hpms.support;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The containers every integration test shares. Each one is started the first time it is asked for and then stays
 * up until the test JVM ends (Testcontainers' Ryuk sidecar removes it), so the suite pays for one PostgreSQL and
 * one Redis start instead of one per test class. The PostgreSQL image is the one {@code docker-compose.yml} runs.
 */
public final class TestContainers {

    private TestContainers() {
    }

    public static PostgreSQLContainer postgres() {
        return PostgresHolder.INSTANCE;
    }

    public static GenericContainer<?> redis() {
        return RedisHolder.INSTANCE;
    }

    private static final class PostgresHolder {
        private static final PostgreSQLContainer INSTANCE = start();

        private static PostgreSQLContainer start() {
            PostgreSQLContainer container = new PostgreSQLContainer("postgres:16-alpine")
                    .withCommand("postgres", "-c", "max_connections=300");
            container.start();
            return container;
        }
    }

    private static final class RedisHolder {
        private static final GenericContainer<?> INSTANCE = start();

        private static GenericContainer<?> start() {
            GenericContainer<?> container = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
            container.start();
            return container;
        }
    }
}
