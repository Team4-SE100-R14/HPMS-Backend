package com.hpms.config;

import com.hpms.service.security.pii.PiiBlindIndex;
import com.hpms.service.security.pii.PiiCipher;
import com.hpms.service.security.pii.PiiField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PiiConfigTest {

    private final PiiConfig config = new PiiConfig();

    private static String b64(int length, byte value) {
        byte[] bytes = new byte[length];
        java.util.Arrays.fill(bytes, value);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Test
    @DisplayName("Should build a working cipher and blind index from valid keys")
    void buildsFromValidProperties() {
        PiiProperties props = new PiiProperties(b64(32, (byte) 1), b64(32, (byte) 3));

        PiiCipher cipher = config.piiCipher(props);
        PiiBlindIndex index = config.piiBlindIndex(props);

        assertThat(cipher.decrypt(cipher.encrypt("0901000001"))).isEqualTo("0901000001");
        assertThat(index.hash(PiiField.PHONE_NUMBER, "0901000001")).hasSize(64);
    }

    @Test
    @DisplayName("Should refuse to start with a missing, malformed or wrong-sized encryption key")
    void rejectsBadEncryptionKey() {
        for (String bad : new String[] {null, "", "  ", "***"}) {
            assertThatThrownBy(() -> config.piiCipher(new PiiProperties(bad, b64(32, (byte) 3))))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("PII_ENCRYPTION_KEY");
        }
        assertThatThrownBy(() -> config.piiCipher(new PiiProperties(b64(16, (byte) 1), b64(32, (byte) 3))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> config.piiCipher(new PiiProperties(b64(33, (byte) 1), b64(32, (byte) 3))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
    }

    @Test
    @DisplayName("Should refuse a blind-index key that is missing, malformed or shorter than 32 bytes")
    void rejectsBadBlindIndexKey() {
        for (String bad : new String[] {null, " ", "***", b64(16, (byte) 3)}) {
            assertThatThrownBy(() -> config.piiBlindIndex(new PiiProperties(b64(32, (byte) 1), bad)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("PII_BLIND_INDEX_KEY");
        }
    }
}
