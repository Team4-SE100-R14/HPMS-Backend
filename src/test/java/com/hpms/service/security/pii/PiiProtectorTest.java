package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;
import com.hpms.service.security.pii.impl.AesGcmPiiCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiProtectorTest {

    private PiiProtector protector;

    @BeforeEach
    void setUp() {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        protector = new PiiProtector(new AesGcmPiiCipher(key), new PiiBlindIndex(key));
    }

    @Test
    @DisplayName("Should produce the ciphertext and the blind index in one call, and nothing else to store")
    void protectsAField() {
        ProtectedPii result = protector.protect(PiiField.CITIZEN_ID, " 079095000123 ");

        assertThat(result.ciphertext()).isNotBlank().doesNotContain("079095000123");
        assertThat(result.hash()).hasSize(64);
        assertThat(protector.reveal(result.ciphertext())).isEqualTo("079095000123");
    }

    @Test
    @DisplayName("The masked view should be worked out from the stored ciphertext")
    void maskedViewOfCiphertext() {
        String stored = protector.protect(PiiField.CITIZEN_ID, "079095000123").ciphertext();

        assertThat(protector.maskedView(PiiField.CITIZEN_ID, stored)).isEqualTo("079xxxxxx123");
        assertThat(protector.maskedView(PiiField.PHONE_NUMBER,
                protector.protect(PiiField.PHONE_NUMBER, "0901234567").ciphertext())).isEqualTo("090xxxx567");
    }

    @Test
    @DisplayName("A row written before protection should still be shown masked, and null stays null")
    void maskedViewOfLegacyAndNull() {
        assertThat(protector.maskedView(PiiField.CITIZEN_ID, "079095000123")).isEqualTo("079xxxxxx123");
        assertThat(protector.maskedView(PiiField.CITIZEN_ID, null)).isNull();
        // a malformed value is hidden completely rather than partly
        assertThat(protector.maskedView(PiiField.PHONE_NUMBER, "12345")).isEqualTo("xxxxx");
    }

    @Test
    @DisplayName("Encrypt should round-trip and leave null alone")
    void encrypt() {
        String stored = protector.encrypt("24 Riverside Avenue");

        assertThat(stored).isNotEqualTo("24 Riverside Avenue");
        assertThat(protector.reveal(stored)).isEqualTo("24 Riverside Avenue");
        assertThat(protector.encrypt(null)).isNull();
    }

    @Test
    @DisplayName("Should return nothing to store for a null or blank value")
    void emptyValuesStoreNothing() {
        assertThat(protector.protect(PiiField.CITIZEN_ID, null)).isEqualTo(ProtectedPii.EMPTY);
        assertThat(protector.protect(PiiField.CITIZEN_ID, "  ")).isEqualTo(ProtectedPii.EMPTY);
    }

    @Test
    @DisplayName("Should search with the same hash that was stored")
    void searchHashMatchesStoredHash() {
        String stored = protector.protect(PiiField.PHONE_NUMBER, "0901234567").hash();

        assertThat(protector.searchHash(PiiField.PHONE_NUMBER, "0901234567")).isEqualTo(stored);
        assertThat(protector.searchHash(PiiField.PHONE_NUMBER, "0901234568")).isNotEqualTo(stored);
    }
}
