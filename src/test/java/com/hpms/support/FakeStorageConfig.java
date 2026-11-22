package com.hpms.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Puts the in-memory {@link FakeObjectStorage} in place of S3 for integration tests. The real S3 beans are switched
 * off by {@code app.storage.type=fake} (see {@link TestSecretsInitializer}).
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeStorageConfig {

    /** One bean, both as the application's {@code ObjectStorage} and as the handle tests use to stage files. */
    @Bean
    public FakeObjectStorage fakeObjectStorage() {
        return new FakeObjectStorage();
    }
}
