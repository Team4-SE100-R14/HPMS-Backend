package com.hpms.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * There are no default keys, so every missing or weak value must stop the application from starting.
 */
class AuthConfigTest {

    private static final String VALID_JWT_SECRET = "a-test-only-secret-with-at-least-32-bytes!";
    private static final String VALID_MFA_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    private final AuthConfig config = new AuthConfig();

    private static AuthProperties props(String jwtSecret, String mfaKey) {
        return new AuthProperties(jwtSecret, mfaKey, true);
    }

    @Test
    @DisplayName("Should refuse a missing or empty JWT secret")
    void shouldRejectMissingJwtSecret() {
        assertThatThrownBy(() -> config.jwtSigningKey(props("", VALID_MFA_KEY)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> config.jwtSigningKey(props(null, VALID_MFA_KEY)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
    }

    @Test
    @DisplayName("Should refuse a JWT secret shorter than 32 bytes")
    void shouldRejectShortJwtSecret() {
        assertThatThrownBy(() -> config.jwtSigningKey(props("too-short", VALID_MFA_KEY)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
    }

    @Test
    @DisplayName("Should accept a JWT secret of at least 32 bytes")
    void shouldAcceptValidJwtSecret() {
        assertThat(config.jwtSigningKey(props(VALID_JWT_SECRET, VALID_MFA_KEY)).getAlgorithm())
                .isEqualTo("HmacSHA256");
    }

    @Test
    @DisplayName("Should refuse a missing or blank MFA encryption key")
    void shouldRejectMissingMfaKey() {
        assertThatThrownBy(() -> config.mfaSecretCipher(props(VALID_JWT_SECRET, "")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MFA_ENCRYPTION_KEY");
        assertThatThrownBy(() -> config.mfaSecretCipher(props(VALID_JWT_SECRET, "   ")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MFA_ENCRYPTION_KEY");
        assertThatThrownBy(() -> config.mfaSecretCipher(props(VALID_JWT_SECRET, null)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MFA_ENCRYPTION_KEY");
    }

    @Test
    @DisplayName("Should refuse an MFA key that is not valid base64 or not 32 bytes")
    void shouldRejectMalformedMfaKey() {
        assertThatThrownBy(() -> config.mfaSecretCipher(props(VALID_JWT_SECRET, "# openssl rand -base64 32")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("base64");
        String sixteenBytes = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> config.mfaSecretCipher(props(VALID_JWT_SECRET, sixteenBytes)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("32 bytes");
    }

    @Test
    @DisplayName("Should build the cipher from a valid base64 key")
    void shouldAcceptValidMfaKey() {
        String roundTrip = config.mfaSecretCipher(props(VALID_JWT_SECRET, VALID_MFA_KEY)).encrypt("hello");
        assertThat(config.mfaSecretCipher(props(VALID_JWT_SECRET, VALID_MFA_KEY)).decrypt(roundTrip))
                .isEqualTo("hello");
    }
}
