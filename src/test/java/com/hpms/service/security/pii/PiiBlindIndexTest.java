package com.hpms.service.security.pii;

import com.hpms.enums.PiiField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PiiBlindIndexTest {

    private static byte[] key(byte value) {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, value);
        return key;
    }

    @Test
    @DisplayName("Should be deterministic and fit the 64-character hash columns")
    void isDeterministic() {
        PiiBlindIndex index = new PiiBlindIndex(key((byte) 1));

        String hash = index.hash(PiiField.CITIZEN_ID, "079095000005");

        assertThat(hash).isEqualTo(index.hash(PiiField.CITIZEN_ID, "079095000005"))
                .hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("Should give different hashes to different values, different fields and different keys")
    void separatesValuesFieldsAndKeys() {
        PiiBlindIndex index = new PiiBlindIndex(key((byte) 1));

        assertThat(index.hash(PiiField.PHONE_NUMBER, "0901000001"))
                .isNotEqualTo(index.hash(PiiField.PHONE_NUMBER, "0901000002"))
                .isNotEqualTo(index.hash(PiiField.EMERGENCY_CONTACT_PHONE, "0901000001"))
                .isNotEqualTo(new PiiBlindIndex(key((byte) 2)).hash(PiiField.PHONE_NUMBER, "0901000001"));
    }

    @Test
    @DisplayName("Should ignore surrounding whitespace and keep null as null")
    void normalizesWhitespace() {
        PiiBlindIndex index = new PiiBlindIndex(key((byte) 1));

        assertThat(index.hash(PiiField.PHONE_NUMBER, "  0901000001 "))
                .isEqualTo(index.hash(PiiField.PHONE_NUMBER, "0901000001"));
        assertThat(index.hash(PiiField.CITIZEN_ID, null)).isNull();
    }
}
