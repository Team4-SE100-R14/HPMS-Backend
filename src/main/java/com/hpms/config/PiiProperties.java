package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Key material for PII protection, bound from {@code app.security.pii.*}. There are deliberately no
 * built-in default keys: both values must come from the environment.
 *
 * @param encryptionKey Base64 of the 32-byte AES-256-GCM key protecting stored PII. Changing it makes
 *                      every stored value undecryptable, and there is no key rotation
 * @param blindIndexKey Base64 of the HMAC-SHA256 key (at least 32 bytes) for the blind-index columns;
 *                      changing it invalidates every stored {@code *_hash}
 */
@ConfigurationProperties(prefix = "app.security.pii")
public record PiiProperties(String encryptionKey, String blindIndexKey) {
}
