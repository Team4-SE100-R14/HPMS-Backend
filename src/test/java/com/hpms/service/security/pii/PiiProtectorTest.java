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
    @DisplayName("Should produce the ciphertext, blind index and masked text in one call")
    void protectsAMaskedField() {
        ProtectedPii result = protector.protect(PiiField.CITIZEN_ID, " 079095000123 ");

        assertThat(result.ciphertext()).isNotBlank().doesNotContain("079095000123");
        assertThat(result.hash()).hasSize(64);
        assertThat(result.masked()).isEqualTo("079xxxxxx123");
        assertThat(protector.reveal(result.ciphertext())).isEqualTo("079095000123");
    }

    @Test
    @DisplayName("Should leave the masked text empty for fields that are never shown masked")
    void skipsMaskForInsuranceNumber() {
        ProtectedPii result = protector.protect(PiiField.HEALTH_INSURANCE_NUMBER, "DN479095000005");

        assertThat(result.ciphertext()).isNotNull();
        assertThat(result.hash()).isNotNull();
        assertThat(result.masked()).isNull();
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
