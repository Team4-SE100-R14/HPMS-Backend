package com.hpms.service.security.pii.impl;

import com.hpms.exception.PiiDecryptionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmPiiCipherTest {

    private AesGcmPiiCipher cipher;

    private static byte[] key(byte value) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, value);
        return key;
    }

    @BeforeEach
    void setUp() {
        cipher = new AesGcmPiiCipher(key((byte) 1));
    }

    @Test
    @DisplayName("Should round-trip a value without leaving it readable in the ciphertext")
    void roundTrips() {
        String encrypted = cipher.encrypt("079095000005");

        assertThat(encrypted).doesNotContain("079095000005");
        assertThat(cipher.decrypt(encrypted)).isEqualTo("079095000005");
    }

    @Test
    @DisplayName("Should produce a different ciphertext every time for the same value")
    void ciphertextIsRandomized() {
        assertThat(cipher.encrypt("0907000007")).isNotEqualTo(cipher.encrypt("0907000007"));
    }

    @Test
    @DisplayName("Should fit the 500-character PII columns and never contain ':' (reserved for a future key id)")
    void ciphertextShapeIsStable() {
        String encrypted = cipher.encrypt("x".repeat(255));

        assertThat(encrypted).hasSizeLessThan(500).doesNotContain(":");
    }

    @Test
    @DisplayName("Should pass null through and round-trip an empty string")
    void handlesNullAndEmpty() {
        assertThat(cipher.encrypt(null)).isNull();
        assertThat(cipher.decrypt(null)).isNull();
        assertThat(cipher.decrypt(cipher.encrypt(""))).isEmpty();
    }

    @Test
    @DisplayName("Should refuse values written under another key")
    void rejectsOtherKey() {
        String encrypted = new AesGcmPiiCipher(key((byte) 2)).encrypt("0903000003");

        assertThatThrownBy(() -> cipher.decrypt(encrypted)).isInstanceOf(PiiDecryptionException.class);
    }

    @Test
    @DisplayName("Should refuse tampered, truncated or legacy plaintext values without leaking them")
    void rejectsInvalidValues() {
        String encrypted = cipher.encrypt("0904000004");
        String tampered = encrypted.substring(0, encrypted.length() - 2)
                + (encrypted.endsWith("AA") ? "BB" : "AA");

        // "079095000123" and "0904000004" are what a not-yet-encrypted seed row would hold
        for (String bad : new String[] {tampered, "", "not-base64!!", "0904000004", "079095000123"}) {
            assertThatThrownBy(() -> cipher.decrypt(bad))
                    .isInstanceOf(PiiDecryptionException.class)
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain("0904000004"));
        }
    }
}
