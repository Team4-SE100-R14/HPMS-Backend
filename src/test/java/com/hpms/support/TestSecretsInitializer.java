package com.hpms.support;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/**
 * Supplies the secrets the application refuses to start without (JWT, MFA, PII keys) as random
 * values generated per test JVM, so no key material is committed anywhere in the repository.
 * Registered for every Spring test context through {@code META-INF/spring.factories}.
 */
public class TestSecretsInitializer implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    /** One set per JVM, so all cached test contexts agree on the keys. */
    private static final Map<String, Object> SECRETS = generate();

    private static Map<String, Object> generate() {
        SecureRandom random = new SecureRandom();
        return Map.of(
                "app.security.jwt-secret", randomBase64(random, 48),
                "app.security.mfa-encryption-key", randomBase64(random, 32),
                "app.security.pii.encryption-key", randomBase64(random, 32),
                "app.security.pii.blind-index-key", randomBase64(random, 32),
                // file storage: tests never reach AWS (integration tests plug in FakeObjectStorage)
                "app.storage.type", "fake",
                "app.storage.bucket", "test-bucket",
                "app.storage.key-prefix", "test");
    }

    private static String randomBase64(SecureRandom random, int bytes) {
        byte[] value = new byte[bytes];
        random.nextBytes(value);
        return Base64.getEncoder().encodeToString(value);
    }

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("testSecrets", SECRETS));
    }
}
