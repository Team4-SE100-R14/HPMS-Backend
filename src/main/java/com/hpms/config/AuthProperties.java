package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Authentication secrets and cookie flags bound from {@code app.security.*}.
 * There are deliberately no built-in default keys: both secrets must come from the environment.
 *
 * @param jwtSecret         HMAC key material used to sign JWTs (at least 32 characters)
 * @param mfaEncryptionKey  Base64 of the 32-byte AES-256-GCM key protecting stored MFA secrets
 * @param cookieSecure      whether the refresh-token cookie carries the {@code Secure} flag
 */
@ConfigurationProperties(prefix = "app.security")
public record AuthProperties(String jwtSecret, String mfaEncryptionKey, boolean cookieSecure) {
}
