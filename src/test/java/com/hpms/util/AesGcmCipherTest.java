package com.hpms.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AesGcmCipherTest {

    private static final byte[] KEY = new byte[32];

    @Test
    @DisplayName("Should round-trip plaintext and produce a different ciphertext each time")
    void shouldRoundTrip() {
        AesGcmCipher cipher = new AesGcmCipher(KEY);

        String first = cipher.encrypt("JBSWY3DPEHPK3PXP");
        String second = cipher.encrypt("JBSWY3DPEHPK3PXP");

        assertThat(first).isNotEqualTo("JBSWY3DPEHPK3PXP").isNotEqualTo(second);
        assertThat(cipher.decrypt(first)).isEqualTo("JBSWY3DPEHPK3PXP");
        assertThat(first.length()).isLessThanOrEqualTo(255);
    }

    @Test
    @DisplayName("Should reject tampered ciphertext")
    void shouldRejectTampering() {
        AesGcmCipher cipher = new AesGcmCipher(KEY);
        byte[] raw = Base64.getDecoder().decode(cipher.encrypt("secret"));
        raw[raw.length - 1] ^= 0x01;

        assertThatThrownBy(() -> cipher.decrypt(Base64.getEncoder().encodeToString(raw)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("Should reject a key that is not 32 bytes")
    void shouldRejectWrongKeyLength() {
        assertThatThrownBy(() -> new AesGcmCipher(new byte[16])).isInstanceOf(IllegalArgumentException.class);
    }
}
