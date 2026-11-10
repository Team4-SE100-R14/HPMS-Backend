package com.hpms.config;

import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Base64;

/**
 * Builds the PII cipher and blind index. Fails fast on missing or malformed keys so a
 * misconfigured node never starts.
 */
@Configuration
@EnableConfigurationProperties(PiiProperties.class)
public class PiiConfig {

    private static final int AES_KEY_BYTES = 32;
    private static final int MIN_BLIND_INDEX_KEY_BYTES = 32;

    @Bean
    public PiiCipher piiCipher(PiiProperties properties) {
        byte[] key = decode(properties.encryptionKey(), "PII_ENCRYPTION_KEY");
        if (key.length != AES_KEY_BYTES) {
            throw new IllegalStateException("PII_ENCRYPTION_KEY must be base64 of exactly 32 bytes");
        }
        return new AesGcmPiiCipher(key);
    }

    @Bean
    public PiiBlindIndex piiBlindIndex(PiiProperties properties) {
        byte[] key = decode(properties.blindIndexKey(), "PII_BLIND_INDEX_KEY");
        if (key.length < MIN_BLIND_INDEX_KEY_BYTES) {
            throw new IllegalStateException(
                    "PII_BLIND_INDEX_KEY must be base64 of at least " + MIN_BLIND_INDEX_KEY_BYTES + " bytes");
        }
        return new PiiBlindIndex(key);
    }

    private static byte[] decode(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set");
        }
        try {
            return Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " must be valid base64", e);
        }
    }
}
